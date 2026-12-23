// Finished copies of videos for watching offline on an iPhone or iPad (docs/API.md, "Copies for offline watching").
//
// Apple devices play MP4 files with H.264 or HEVC. "original" keeps the picture exactly as it is and only repackages the file,
// which takes about as long as copying it; the sizes in QUALITIES are converted. Copies are made one after another in
// <dataDir>/offline and deleted once the devices that asked have them.
import { spawn } from 'node:child_process';
import crypto from 'node:crypto';
import fs from 'node:fs';
import fsp from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { QUALITIES, SOFTWARE, hasZscale, pickEncoder, qualitiesFor, videoFilter } from './convert.js';
import { tool } from './util.js';

/** Sound Apple devices play inside an MP4. */
const APPLE_AUDIO = new Set(['aac', 'ac3', 'eac3', 'alac', 'mp3']);
const KEEP_MS = 48 * 3600_000; // a finished copy nobody has collected
const ALONE_MS = 10 * 60_000; // an unfinished one nobody is waiting for any more
const SPARE_BYTES = 2 * 1024 ** 3; // always left free on the PC

/** Can the picture stay as it is? */
export function applePicture(info) {
  if (info.videoCodec === 'h264') return /^yuvj?420p$/.test(info.pixFmt || '');
  return info.videoCodec === 'hevc' && /^yuv420p(10le)?$/.test(info.pixFmt || '');
}

/** Does the file play on an Apple device exactly as it is? */
export function appleFile(info, file) {
  return /\.(mp4|m4v|mov)$/i.test(file) && applePicture(info) && (info.videoCodec !== 'hevc' || info.videoTag === 'hvc1') && info.audio.every((a) => APPLE_AUDIO.has(a.codec));
}

/** What a device can choose from, with sizes; the ones that aren't exact say so. */
export function offlineChoices(info, file, size) {
  const at = (kbps) => Math.round((kbps * 125 * info.durationMs) / 1000);
  const keep = applePicture(info);
  const out = keep ? [{ id: 'original', label: 'Original', bytes: size, exact: appleFile(info, file) }] : [];
  for (const q of qualitiesFor(info)) {
    // Converting to something as big as the original only makes it look worse.
    if (keep && at(q.kbps) > size * 0.9) continue;
    out.push({ id: q.id, label: q.label, bytes: at(q.kbps), exact: false });
  }
  return out;
}

export function offlineArgs({ file, out, info, quality, encoder, tonemap, hwDecode }) {
  // Text subtitles go inside the copy, where Apple's player lists them by itself.
  const text = info.subtitles || [];
  const head = ['-v', 'error', '-nostdin', '-y', '-progress', 'pipe:1', '-nostats', ...(hwDecode ? ['-hwaccel', 'auto'] : []), '-i', file,
    '-map', '0:V:0', '-map', '0:a?', ...text.flatMap((s) => ['-map', `0:s:${s.id.slice(1)}`]), '-dn', '-map_chapters', '-1'];
  const sound = info.audio.flatMap((a, i) => {
    if (quality === 'original' && APPLE_AUDIO.has(a.codec)) return [`-c:a:${i}`, 'copy'];
    const surround = quality === 'original' && a.channels > 2;
    return [`-c:a:${i}`, 'aac', `-ac:a:${i}`, surround ? '6' : '2', `-b:a:${i}`, surround ? '448k' : `${QUALITIES[quality]?.audio || 192}k`];
  });
  const picture = quality === 'original'
    ? ['-c:v', 'copy', ...(info.videoCodec === 'hevc' ? ['-tag:v', 'hvc1'] : [])]
    : ['-vf', videoFilter(info, QUALITIES[quality], encoder, tonemap), '-c:v', encoder.name, ...encoder.args,
      '-b:v', `${QUALITIES[quality].kbps}k`, '-maxrate', `${Math.round(QUALITIES[quality].kbps * 1.25)}k`, '-bufsize', `${QUALITIES[quality].kbps * 2}k`, '-g', '120'];
  return [...head, ...picture, ...sound, ...(text.length ? ['-c:s', 'mov_text'] : []), '-max_muxing_queue_size', '4096', '-f', 'mp4', out];
}

export class OfflineCopies {
  /** @param converter used for what's in a file. onRun/onStop: the scanner stays off the disk in between. */
  constructor({ dir, converter, log = () => {}, onRun = () => {}, onStop = () => {} }) {
    Object.assign(this, { dir, converter, log, onRun, onStop });
    this.jobs = new Map(); // key → {key, file, info, quality, state, progress, error, out, size, owners, waiting, usedAt}
    this.running = null;
    this.timer = setInterval(() => this.sweep().catch(() => {}), 60_000);
    this.timer.unref?.();
    // Copies from before a restart: finished ones can still be collected, half-made ones are useless.
    try { for (const f of fs.readdirSync(dir)) if (!f.endsWith('.mp4')) fs.rmSync(path.join(dir, f), { force: true }); } catch { /* none yet */ }
  }

  /** The job for one file in one quality; `ask` starts it. Every device that asked is remembered in `owners`. */
  async job({ file, version, quality, owner, ask }) {
    const key = crypto.createHash('sha256').update(`${file}|${version}|${quality}`).digest('hex').slice(0, 24);
    let j = this.jobs.get(key);
    if (j?.state === 'ready' && !j.source && !fs.existsSync(j.out)) { this.jobs.delete(key); j = null; }
    if (!j || (j.state === 'failed' && ask)) {
      const info = await this.converter.info(file, version);
      if (!info.durationMs || !info.videoCodec) throw Object.assign(new Error("The PC can't read this video."), { code: 'unreadable' });
      if (quality === 'original' ? !applePicture(info) : !Object.hasOwn(QUALITIES, quality)) throw Object.assign(new Error('No such quality'), { code: 'bad_quality' });
      const source = quality === 'original' && appleFile(info, file);
      const out = source ? file : path.join(this.dir, `${key}.mp4`);
      const there = await fsp.stat(out).catch(() => null);
      if (!there && !ask) return null;
      // Two requests can get here together: the first one's job counts.
      j = this.jobs.get(key);
      if (!j || j.state === 'failed') {
        j = { key, file, info, quality, source, out, state: there ? 'ready' : 'queued', progress: there ? 1 : 0, error: null, size: there?.size || 0, owners: new Set(), waiting: new Set(), usedAt: Date.now() };
        this.jobs.set(key, j);
      }
    }
    j.usedAt = Date.now();
    if (ask) { j.owners.add(owner); this.#next(); }
    return j;
  }

  /** Resolves with the job when it's ready; rejects when it failed or `signal` fires. */
  ready(j, signal) {
    if (j.state === 'ready') return Promise.resolve(j);
    return new Promise((resolve, reject) => {
      const end = () => { j.waiting.delete(check); signal?.removeEventListener('abort', gone); j.usedAt = Date.now(); };
      const check = () => {
        if (j.state === 'ready') { end(); resolve(j); } else if (j.state === 'failed') { end(); reject(new Error(j.error)); }
      };
      const gone = () => { end(); reject(new Error('gone')); };
      j.waiting.add(check);
      if (signal?.aborted) gone(); else signal?.addEventListener('abort', gone);
      check();
    });
  }

  /** A device has its copy, or doesn't want it any more. The last one out deletes it. */
  async release({ file, version, quality, owner }) {
    const j = await this.job({ file, version, quality, owner, ask: false }).catch(() => null);
    if (!j) return;
    j.owners.delete(owner);
    if (!j.owners.size) await this.#drop(j);
  }

  async #drop(j) {
    if (this.jobs.get(j.key) === j) this.jobs.delete(j.key);
    j.state = 'failed'; j.error = 'cancelled';
    if (this.running?.job === j) this.running.proc?.kill('SIGKILL');
    for (const w of [...j.waiting]) w();
    // Windows won't delete a file that is still being read; sweep() tries again.
    if (!j.source) await fsp.rm(j.out, { force: true }).catch(() => {});
  }

  async sweep(now = Date.now()) {
    for (const j of [...this.jobs.values()]) {
      const idle = now - j.usedAt;
      if (j.state === 'ready' || j.state === 'failed' ? idle > KEEP_MS : !j.waiting.size && idle > ALONE_MS) await this.#drop(j);
    }
    for (const f of await fsp.readdir(this.dir).catch(() => [])) {
      if (this.jobs.has(f.split('.')[0])) continue;
      const st = await fsp.stat(path.join(this.dir, f)).catch(() => null);
      if (st && now - st.mtimeMs > KEEP_MS) await fsp.rm(path.join(this.dir, f), { force: true }).catch(() => {});
    }
  }

  #next() {
    if (this.running) return;
    const j = [...this.jobs.values()].find((x) => x.state === 'queued');
    if (!j) return;
    this.running = { job: j, proc: null };
    j.state = 'preparing';
    this.onRun();
    this.#make(j).then(
      (size) => { if (j.state !== 'preparing') return; j.size = size; j.progress = 1; j.state = 'ready'; j.usedAt = Date.now(); this.log(`[offline] ready: ${path.basename(j.file)} (${j.quality})`); },
      (e) => { if (j.state !== 'preparing') return; j.state = 'failed'; j.error = e.message; this.log(`[offline] ${path.basename(j.file)}: ${e.message}`); },
    ).finally(() => {
      this.running = null;
      this.onStop();
      for (const w of [...j.waiting]) w();
      this.#next();
    });
  }

  async #make(j) {
    await fsp.mkdir(this.dir, { recursive: true });
    const size = (await fsp.stat(j.file)).size;
    const need = offlineChoices(j.info, j.file, size).find((c) => c.id === j.quality)?.bytes || size;
    const disk = await fsp.statfs(this.dir).catch(() => null);
    if (disk && disk.bavail * disk.bsize < need + SPARE_BYTES) throw new Error("The PC doesn't have enough free space to prepare this video.");
    const part = path.join(this.dir, `${j.key}.part`);
    const keep = j.quality === 'original';
    const [encoder, tonemap] = keep ? [null, false] : await Promise.all([pickEncoder(this.log), j.info.hdr ? hasZscale() : false]);
    try {
      try {
        await this.#ffmpeg(j, offlineArgs({ file: j.file, out: part, info: j.info, quality: j.quality, encoder, tonemap, hwDecode: !keep }));
      } catch (e) {
        if (keep || j.state !== 'preparing') throw e;
        this.log(`[offline] ${path.basename(j.file)}: trying again with the processor (${e.message})`);
        await this.#ffmpeg(j, offlineArgs({ file: j.file, out: part, info: j.info, quality: j.quality, encoder: SOFTWARE, tonemap, hwDecode: false }));
      }
      if (j.state !== 'preparing') throw new Error('cancelled');
      await fsp.rename(part, j.out);
      return (await fsp.stat(j.out)).size;
    } finally {
      await fsp.rm(part, { force: true }).catch(() => {});
    }
  }

  #ffmpeg(j, args) {
    return new Promise((resolve, reject) => {
      if (j.state !== 'preparing') { reject(new Error('cancelled')); return; }
      const proc = spawn(tool('ffmpeg'), args, { windowsHide: true, stdio: ['ignore', 'pipe', 'pipe'] });
      this.running.proc = proc;
      // Watching something at the same time matters more.
      try { os.setPriority(proc.pid, os.constants.priority.PRIORITY_BELOW_NORMAL); } catch { /* not allowed */ }
      let err = '';
      proc.stdout.on('data', (d) => {
        const at = [...String(d).matchAll(/out_time_us=(\d+)/g)].pop();
        if (at) j.progress = Math.min(0.99, Number(at[1]) / 1000 / j.info.durationMs);
      });
      proc.stderr.on('data', (d) => { err = (err + d).slice(-2000); });
      proc.on('error', reject);
      proc.on('close', (code) => (code === 0 ? resolve() : reject(new Error(err.trim().split('\n').pop() || `ffmpeg stopped (${code})`))));
    });
  }

  stop() { clearInterval(this.timer); for (const j of this.jobs.values()) if (j.state === 'queued') j.state = 'failed'; this.running?.proc?.kill('SIGKILL'); }
}
