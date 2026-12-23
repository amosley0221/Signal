// Converts video while it plays, so anything on the PC plays on any device and over slow connections.
//
// Output is HLS with fragmented-MP4 segments (H.264 + stereo AAC), which phones, browsers, Chromecast and TVs all play.
// ffmpeg writes one fragment per forced keyframe to a pipe; the agent keeps a few segments around the playback position
// in memory and stops reading when it is far enough ahead, which pauses ffmpeg. Nothing is written to disk.
import { spawn } from 'node:child_process';
import path from 'node:path';
import { hasExecutable, run, tool } from './util.js';

export const SEGMENT_SEC = 4;
const AHEAD = 10; // segments made in advance (40 s)
const BEHIND = 4; // segments kept after they were played (small skips back)
const WAIT_MS = 45_000;
const IDLE_MS = 90_000;
const MAX_RUNNING = 3;
/** Everything plays this much later, so the encoder's silent lead-in (1024 samples) never falls before zero. */
const LEAD = 1024 / 48000;

/** width/height are limits (never upscaled); kbps is the video bitrate. */
export const QUALITIES = {
  1080: { label: '1080p', width: 1920, height: 1080, kbps: 8000, audio: 192 },
  720: { label: '720p', width: 1280, height: 720, kbps: 3500, audio: 160 },
  480: { label: '480p', width: 854, height: 480, kbps: 1400, audio: 128 },
};

// ---- what's in the file ------------------------------------------------------------------------

const TEXT_SUBS = new Set(['subrip', 'srt', 'ass', 'ssa', 'mov_text', 'webvtt', 'text']);
const LANG = (() => { try { return new Intl.DisplayNames(['en'], { type: 'language' }); } catch { return null; } })();
function langName(code) {
  if (!code || code === 'und') return null;
  try { return LANG?.of(code) || code; } catch { return code; }
}

/** The parts of ffprobe's answer the player and converter need. */
export function describeVideo(j) {
  const streams = j.streams || [];
  const v = streams.find((s) => s.codec_type === 'video' && !s.disposition?.attached_pic);
  const hdr = !!v && (['smpte2084', 'arib-std-b67'].includes(v.color_transfer) || (v.side_data_list || []).some((d) => /DOVI|Dolby Vision/i.test(d.side_data_type || '')));
  const formats = String(j.format?.format_name || '').split(',');
  const tag = (s, k) => s.tags?.[k] || s.tags?.[k.toUpperCase()] || null;
  const dur = Number(v?.duration) || Number(j.format?.duration) || 0;
  const audio = streams.filter((s) => s.codec_type === 'audio').map((s, i) => {
    const language = tag(s, 'language');
    const ch = { 1: 'mono', 2: 'stereo', 6: '5.1', 8: '7.1' }[s.channels] || (s.channels ? `${s.channels} ch` : null);
    return {
      index: i, codec: s.codec_name || null, channels: s.channels || null, language: language && language !== 'und' ? language : null, default: !!s.disposition?.default,
      label: [tag(s, 'title') || langName(language) || `Track ${i + 1}`, ch].filter(Boolean).join(' · '),
    };
  });
  const subtitles = streams.filter((s) => s.codec_type === 'subtitle').map((s, i) => ({ i, s })).filter(({ s }) => TEXT_SUBS.has(s.codec_name)).map(({ i, s }) => ({
    id: `e${i}`, language: tag(s, 'language') || 'und', format: 'vtt',
    label: `${tag(s, 'title') || langName(tag(s, 'language')) || `Subtitles ${i + 1}`}${s.disposition?.forced ? ' (Forced)' : ''}`,
  }));
  const web = !!v && formats.includes('mp4') && v.codec_name === 'h264' && /^yuvj?420p$/.test(v.pix_fmt || '')
    && audio.every((a) => ['aac', 'mp3'].includes(a.codec));
  return {
    durationMs: Math.round(dur * 1000), width: v?.width || 0, height: v?.height || 0, hdr,
    videoCodec: v?.codec_name || null, pixFmt: v?.pix_fmt || null, videoTag: v?.codec_tag_string || null, sar: /^\d+:\d+$/.test(v?.sample_aspect_ratio || '') && !['0:1', '1:1'].includes(v.sample_aspect_ratio) ? v.sample_aspect_ratio : null,
    /** Of the whole file, so a player can tell whether converting would save anything. */
    kbps: Math.round((Number(j.format?.bit_rate) || 0) / 1000),
    audio, subtitles,
    /** Plays as it is in browsers and on Chromecast, without converting. */
    webSafe: web,
  };
}

/** Which qualities make sense: none above the file's own size, but always at least one. */
export function qualitiesFor(info) {
  const ids = Object.keys(QUALITIES).map(Number).sort((a, b) => b - a);
  const fit = ids.filter((q, i) => {
    const below = QUALITIES[ids[i + 1]];
    return !below || info.width > below.width || info.height > below.height || !info.width;
  });
  return fit.map((q) => ({ id: String(q), label: QUALITIES[q].label, kbps: QUALITIES[q].kbps + QUALITIES[q].audio }));
}

/** Number of segments and their lengths in seconds. A tiny tail is joined to the last segment. */
export function segmentLengths(durationMs) {
  const total = durationMs / 1000;
  let n = Math.max(1, Math.ceil(total / SEGMENT_SEC));
  if (n > 1 && total - (n - 1) * SEGMENT_SEC < 1) n--;
  return Array.from({ length: n }, (_, i) => (i < n - 1 ? SEGMENT_SEC : Math.max(0.1, total - i * SEGMENT_SEC)));
}

/** The whole video as an HLS playlist. `query` is added to every address (quality, audio track, token). */
export function playlist(durationMs, query, startSec = 0) {
  const segs = segmentLengths(durationMs);
  const first = Math.min(segs.length - 1, Math.max(0, Math.floor(startSec / SEGMENT_SEC)));
  return [
    '#EXTM3U', '#EXT-X-VERSION:7', `#EXT-X-TARGETDURATION:${Math.ceil(Math.max(...segs))}`, '#EXT-X-MEDIA-SEQUENCE:0', '#EXT-X-PLAYLIST-TYPE:VOD', '#EXT-X-INDEPENDENT-SEGMENTS',
    `#EXT-X-MAP:URI="init.mp4?${query}&s=${first}"`,
    ...segs.flatMap((d, i) => [`#EXTINF:${d.toFixed(3)},`, `${i}.m4s?${query}`]),
    '#EXT-X-ENDLIST', '',
  ].join('\n');
}

// ---- ffmpeg --------------------------------------------------------------------------------------

const ENCODERS = [
  { name: 'h264_nvenc', label: 'NVIDIA', args: ['-preset', 'p4', '-rc', 'vbr', '-forced-idr', '1'] },
  { name: 'h264_qsv', label: 'Intel Quick Sync', args: ['-preset', 'veryfast', '-forced_idr', '1'] },
  { name: 'h264_amf', label: 'AMD', args: ['-quality', 'speed', '-rc', 'vbr_peak', '-forced_idr', '1'] },
];
export const SOFTWARE = { name: 'libx264', label: 'processor', args: ['-preset', 'veryfast', '-sc_threshold', '0'] };

let encoderP = null;
/** The first graphics-card encoder that really works on this PC, else the processor. Tested once. */
export function pickEncoder(log = () => {}) {
  encoderP ||= (async () => {
    for (const e of ENCODERS) {
      try {
        await run('ffmpeg', ['-v', 'error', '-nostdin', '-f', 'lavfi', '-i', 'color=c=black:s=640x360:r=24:d=0.5', '-vf', 'format=nv12', '-c:v', e.name, ...e.args, '-b:v', '1M', '-bf', '0', '-f', 'null', '-'], { timeoutMs: 15000 });
        log(`[convert] using the graphics card (${e.label})`);
        return e;
      } catch { /* not on this PC */ }
    }
    log('[convert] no graphics-card encoder: using the processor');
    return SOFTWARE;
  })();
  return encoderP;
}

let zscaleP = null;
export const hasZscale = () => (zscaleP ||= run('ffmpeg', ['-hide_banner', '-filters'], { timeoutMs: 15000 }).then((s) => /\bzscale\b/.test(s) && /\btonemap\b/.test(s), () => false));

/** Fits the picture into quality `q`, in a form every device shows correctly. */
export function videoFilter(info, q, encoder, tonemap) {
  const vf = ['yadif=deint=interlaced'];
  if (info.sar) vf.push('scale=trunc(iw*sar/2)*2:ih', 'setsar=1');
  vf.push(`scale=w='min(${q.width},iw)':h='min(${q.height},ih)':force_original_aspect_ratio=decrease:force_divisible_by=2`);
  // HDR shown on a normal screen looks grey and washed out unless its brightness is mapped.
  if (info.hdr && tonemap) vf.push('zscale=t=linear:npl=100', 'format=gbrpf32le', 'zscale=p=bt709', 'tonemap=tonemap=hable:desat=0', 'zscale=t=bt709:m=bt709:r=tv');
  vf.push(`format=${encoder.name === 'libx264' ? 'yuv420p' : 'nv12'}`);
  return vf.join(',');
}

export function ffmpegArgs({ file, info, quality, audio, startSec, encoder, tonemap, hwDecode }) {
  const q = QUALITIES[quality];
  return [
    '-v', 'error', '-nostdin', ...(hwDecode ? ['-hwaccel', 'auto'] : []), ...(startSec ? ['-ss', String(startSec)] : []), '-i', file,
    '-map', '0:V:0', '-map', `0:a:${audio}?`, '-sn', '-dn', '-map_metadata', '-1', '-map_chapters', '-1',
    '-vf', videoFilter(info, q, encoder, tonemap), '-c:v', encoder.name, ...encoder.args,
    '-b:v', `${q.kbps}k`, '-maxrate', `${Math.round(q.kbps * 1.25)}k`, '-bufsize', `${q.kbps * 2}k`,
    // No B-frames: every restart lines up exactly with the segments before it.
    '-bf', '0', '-g', '600', '-force_key_frames', `expr:gte(t,n_forced*${SEGMENT_SEC})`,
    '-c:a', 'aac', '-ac', '2', '-ar', '48000', '-b:a', `${q.audio}k`, '-af', 'aresample=async=1000',
    // The sound's lead-in and a late first picture go into the header (delay_moov); readTracks() moves them into the pieces.
    '-max_muxing_queue_size', '4096',
    '-f', 'mp4', '-movflags', 'frag_keyframe+delay_moov+default_base_moof+skip_trailer', 'pipe:1',
  ];
}

// ---- fragmented MP4 ------------------------------------------------------------------------------

function* boxes(buf, start = 0, end = buf.length) {
  let p = start;
  while (p + 8 <= end) {
    let size = buf.readUInt32BE(p);
    let head = 8;
    if (size === 1) { size = Number(buf.readBigUInt64BE(p + 8)); head = 16; }
    if (size < head || p + size > end) return;
    yield { type: buf.toString('latin1', p + 4, p + 8), start: p, body: p + head, end: p + size };
    p += size;
  }
}
const child = (buf, b, type) => { for (const x of boxes(buf, b.body, b.end)) if (x.type === type) return x; return null; };

/**
 * Track id → {timescale, video, offset} from a moov box. `offset` (seconds) is where the track starts according to its
 * edit list, which is then blanked: it differs on every start, and players would only read it once.
 */
export function readTracks(buf) {
  const out = new Map();
  for (const m of boxes(buf)) {
    if (m.type !== 'moov') continue;
    const mvhd = child(buf, m, 'mvhd');
    const movieScale = buf.readUInt32BE(mvhd.body + (buf[mvhd.body] === 1 ? 20 : 12));
    for (const t of boxes(buf, m.body, m.end)) {
      if (t.type !== 'trak') continue;
      const tkhd = child(buf, t, 'tkhd');
      const mdia = child(buf, t, 'mdia');
      const mdhd = child(buf, mdia, 'mdhd');
      const hdlr = child(buf, mdia, 'hdlr');
      const timescale = buf.readUInt32BE(mdhd.body + (buf[mdhd.body] === 1 ? 20 : 12));
      let offset = 0;
      const edts = child(buf, t, 'edts');
      const elst = edts && child(buf, edts, 'elst');
      if (elst) {
        const v1 = buf[elst.body] === 1;
        for (let i = 0, e = elst.body + 8; i < buf.readUInt32BE(elst.body + 4); i++, e += v1 ? 20 : 12) {
          const len = v1 ? Number(buf.readBigUInt64BE(e)) : buf.readUInt32BE(e);
          const media = v1 ? Number(buf.readBigInt64BE(e + 8)) : buf.readInt32BE(e + 4);
          if (media === -1) offset += len / movieScale; else { offset -= media / timescale; break; }
        }
        buf.write('free', edts.start + 4, 'latin1');
      }
      out.set(buf.readUInt32BE(tkhd.body + (buf[tkhd.body] === 1 ? 20 : 12)), {
        timescale, offset,
        video: buf.toString('latin1', hdlr.body + 8, hdlr.body + 12) === 'vide',
      });
    }
  }
  return out;
}

/** Moves a moof's timestamps `startSec` later (in place, never below zero). Returns when its video starts and ends, in seconds. */
export function shiftFragment(buf, tracks, startSec) {
  let from = null; let to = null;
  for (const m of boxes(buf)) {
    if (m.type !== 'moof') continue;
    for (const t of boxes(buf, m.body, m.end)) {
      if (t.type !== 'traf') continue;
      const tfhd = child(buf, t, 'tfhd');
      const track = tracks.get(buf.readUInt32BE(tfhd.body + 4));
      const tfdt = child(buf, t, 'tfdt');
      if (!track || !tfdt) continue;
      const v1 = buf[tfdt.body] === 1;
      const at = Math.max(0, (v1 ? Number(buf.readBigUInt64BE(tfdt.body + 4)) : buf.readUInt32BE(tfdt.body + 4)) + Math.round((startSec + track.offset) * track.timescale));
      if (v1) buf.writeBigUInt64BE(BigInt(at), tfdt.body + 4);
      else buf.writeUInt32BE(at, tfdt.body + 4);
      if (!track.video) continue;
      const hf = buf.readUIntBE(tfhd.body + 1, 3);
      let p = tfhd.body + 8 + (hf & 1 ? 8 : 0) + (hf & 2 ? 4 : 0);
      const defDur = hf & 8 ? buf.readUInt32BE(p) : 0;
      let len = 0;
      for (const r of boxes(buf, t.body, t.end)) {
        if (r.type !== 'trun') continue;
        const f = buf.readUIntBE(r.body + 1, 3);
        const count = buf.readUInt32BE(r.body + 4);
        p = r.body + 8 + (f & 1 ? 4 : 0) + (f & 4 ? 4 : 0);
        const step = (f & 0x100 ? 4 : 0) + (f & 0x200 ? 4 : 0) + (f & 0x400 ? 4 : 0) + (f & 0x800 ? 4 : 0);
        if (f & 0x100) for (let i = 0; i < count; i++) len += buf.readUInt32BE(p + i * step);
        else len += count * defDur;
      }
      from = at / track.timescale;
      to = (at + len) / track.timescale;
    }
  }
  return from == null ? null : { from, to };
}

// ---- one video being converted --------------------------------------------------------------------

class Session {
  constructor(opts) {
    Object.assign(this, opts); // file, info, quality, audio, encoder, tonemap, log, onRun, onStop
    this.count = segmentLengths(this.info.durationMs).length;
    this.segs = new Map(); // index → [Buffer]
    this.done = new Set();
    this.waiters = new Set();
    this.init = null;
    this.proc = null;
    this.next = 0;
    this.wanted = 0;
    this.software = false;
    this.usedAt = Date.now();
  }

  #start(n) {
    this.stop();
    this.segs.clear(); this.done.clear();
    this.next = n; this.wanted = n; this.ended = false; this.error = null;
    const encoder = this.software ? SOFTWARE : this.encoder;
    const args = ffmpegArgs({ file: this.file, info: this.info, quality: this.quality, audio: this.audio, startSec: n * SEGMENT_SEC, encoder, tonemap: this.tonemap, hwDecode: !this.software });
    const proc = spawn(tool('ffmpeg'), args, { windowsHide: true, stdio: ['ignore', 'pipe', 'pipe'] });
    this.proc = proc;
    this.onRun();
    let pending = []; let size = 0; let need = 8; let err = '';
    let tracks = null; let head = []; let moof = null;
    const onBox = (type, buf) => {
      if (type === 'ftyp') head = [buf];
      else if (type === 'moov') { head.push(buf); tracks = readTracks(buf); this.init ||= Buffer.concat(head); this.#wake(); } else if (type === 'moof') moof = buf;
      else if (type === 'mdat' && moof && tracks) {
        const t = shiftFragment(moof, tracks, n * SEGMENT_SEC + LEAD);
        this.#add(t, Buffer.concat([moof, buf]), n);
        moof = null;
      }
    };
    proc.stdout.on('data', (d) => {
      if (this.proc !== proc) return;
      pending.push(d); size += d.length;
      while (size >= need) {
        const buf = pending.length === 1 ? pending[0] : Buffer.concat(pending);
        let len = buf.readUInt32BE(0);
        if (len === 1 && buf.length >= 16) len = Number(buf.readBigUInt64BE(8));
        if (buf.length < len || (len === 1 && buf.length < 16)) { pending = [buf]; need = len === 1 ? 16 : len; break; }
        const type = buf.toString('latin1', 4, 8);
        const rest = buf.subarray(len);
        pending = rest.length ? [rest] : []; size = rest.length; need = 8;
        onBox(type, buf.subarray(0, len));
      }
      this.#pace();
    });
    proc.stderr.on('data', (d) => { err = (err + d).slice(-2000); });
    const finish = (code) => {
      if (this.proc !== proc) return;
      this.proc = null;
      this.onStop();
      const made = this.segs.size > 0;
      if (code !== 0 && !made && !this.software) {
        // The graphics card refused this file (or is busy): do it with the processor instead.
        this.log(`[convert] ${path.basename(this.file)}: trying again with the processor (${err.trim().split('\n').pop() || `exit ${code}`})`);
        this.software = true; this.init = null;
        this.#start(this.wanted);
        return;
      }
      if (code !== 0) this.log(`[convert] ${path.basename(this.file)}: ${err.trim().split('\n').pop() || `ffmpeg stopped (${code})`}`);
      this.ended = code === 0 || made;
      if (code !== 0 && !made) this.error = err.trim().split('\n').pop() || 'conversion failed';
      for (const k of this.segs.keys()) this.done.add(k);
      this.#wake();
    };
    proc.on('error', (e) => { err += e.message; finish(1); });
    proc.on('close', (code) => finish(code ?? 1));
  }

  #add(t, buf, startIndex) {
    const last = this.count - 1;
    // Segments are named by time, so an extra keyframe from the encoder can't shift the numbering.
    const i = Math.min(last, Math.max(startIndex, t ? Math.floor((t.from + 0.15) / SEGMENT_SEC) : this.next));
    if (!this.segs.has(i)) this.segs.set(i, []);
    this.segs.get(i).push(buf);
    // Everything before this one is finished; this one too when it reaches the next segment (the last waits for the end).
    for (const k of this.segs.keys()) if (k < i) this.done.add(k);
    if (i < last && t && t.to >= (i + 1) * SEGMENT_SEC - 0.15) this.done.add(i);
    this.next = this.done.has(i) ? i + 1 : i;
    this.#wake();
  }

  /** Stop reading (which pauses ffmpeg) while far enough ahead, and forget what was played. */
  #pace() {
    const out = this.proc?.stdout;
    if (!out) return;
    if (this.next > this.wanted + AHEAD) out.pause(); else if (out.isPaused()) out.resume();
    for (const k of this.segs.keys()) if (k < this.wanted - BEHIND) { this.segs.delete(k); this.done.delete(k); }
  }

  #wake() { for (const w of [...this.waiters]) w(); }

  #until(test, signal) {
    return new Promise((resolve, reject) => {
      const end = (fn, v) => { clearTimeout(timer); this.waiters.delete(check); signal?.removeEventListener('abort', aborted); fn(v); };
      const check = () => {
        const v = test();
        if (v) end(resolve, v);
        else if (this.error) end(reject, new Error(this.error));
      };
      const aborted = () => end(reject, new Error('gone'));
      const timer = setTimeout(() => end(reject, new Error('timed out')), WAIT_MS);
      this.waiters.add(check);
      signal?.addEventListener('abort', aborted);
      check();
    });
  }

  async getInit(startIndex, signal) {
    this.usedAt = Date.now();
    if (!this.init && !this.proc) this.#start(Math.min(this.count - 1, Math.max(0, startIndex)));
    return this.#until(() => this.init, signal);
  }

  async getSegment(n, signal) {
    this.usedAt = Date.now();
    if (n < 0 || n >= this.count) return null;
    const have = this.done.has(n);
    const coming = this.proc && n >= this.next && n <= this.next + 3;
    if (!have && !coming && !(this.ended && n >= this.next)) this.#start(n);
    this.wanted = n;
    this.#pace();
    const parts = await this.#until(() => {
      if (this.done.has(n)) return this.segs.get(n);
      // The picture ended a little before the file said it would: an empty piece instead of an error.
      if (this.ended && !this.proc) return this.segs.get(n) || [Buffer.from([0, 0, 0, 8, 0x66, 0x72, 0x65, 0x65])];
      return null;
    }, signal);
    this.usedAt = Date.now();
    return Buffer.concat(parts);
  }

  stop() {
    const p = this.proc;
    if (!p) return;
    this.proc = null;
    p.stdout.destroy();
    p.kill('SIGKILL');
    this.onStop();
  }

  /** Free the memory and the encoder; the next request starts again where it is needed. */
  sleep() { this.stop(); this.segs.clear(); this.done.clear(); this.ended = false; }
}

export class Converter {
  constructor({ log = () => {}, onRun = () => {}, onStop = () => {} } = {}) {
    this.log = log; this.onRun = onRun; this.onStop = onStop;
    this.sessions = new Map();
    this.infos = new Map();
    this.subs = new Map();
    this.timer = setInterval(() => {
      const now = Date.now();
      for (const [k, s] of this.sessions) {
        if (now - s.usedAt < IDLE_MS) continue;
        s.sleep();
        if (now - s.usedAt > 6 * 3600_000) this.sessions.delete(k);
      }
    }, 15_000);
    this.timer.unref?.();
  }

  static available() { return Promise.all([hasExecutable('ffmpeg'), hasExecutable('ffprobe')]).then((a) => a.every(Boolean)); }

  /** describeVideo() of a file, remembered until the file changes. */
  async info(file, version = '') {
    const key = `${file}|${version}`;
    if (!this.infos.has(key)) {
      if (this.infos.size > 500) this.infos.clear();
      const p = run('ffprobe', ['-v', 'error', '-print_format', 'json', '-show_format', '-show_streams', file], { timeoutMs: 60000 }).then((s) => describeVideo(JSON.parse(s)));
      p.catch(() => this.infos.delete(key));
      this.infos.set(key, p);
    }
    return this.infos.get(key);
  }

  async session({ owner, file, version = '', quality, audio }) {
    const info = await this.info(file, version);
    const [encoder, tonemap] = await Promise.all([pickEncoder(this.log), info.hdr ? hasZscale() : false]);
    const key = [owner, file, version, quality, audio].join('|');
    let s = this.sessions.get(key);
    if (!s) {
      s = new Session({ file, info, quality, audio, encoder, tonemap, log: this.log, onStop: this.onStop,
        onRun: () => {
          this.onRun();
          // Only a few at a time: the one unused for longest makes room.
          const running = [...this.sessions.values()].filter((x) => x.proc && x !== s).sort((a, b) => a.usedAt - b.usedAt);
          while (running.length >= MAX_RUNNING) running.shift().sleep();
        } });
      this.sessions.set(key, s);
    }
    return s;
  }

  /** A text subtitle track inside the video, as WebVTT. Reading it means reading the whole file once, so it's kept. */
  subtitle(file, version, index) {
    const key = `${file}|${version}|${index}`;
    if (!this.subs.has(key)) {
      if (this.subs.size > 60) this.subs.delete(this.subs.keys().next().value);
      const p = run('ffmpeg', ['-v', 'error', '-nostdin', '-i', file, '-map', `0:s:${index}`, '-c:s', 'webvtt', '-f', 'webvtt', 'pipe:1'], { timeoutMs: 30 * 60_000 });
      p.catch(() => this.subs.delete(key));
      this.subs.set(key, p);
    }
    return this.subs.get(key);
  }

  stop() { clearInterval(this.timer); for (const s of this.sessions.values()) s.stop(); this.sessions.clear(); }
}
