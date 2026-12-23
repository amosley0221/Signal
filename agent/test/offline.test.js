import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync, spawnSync } from 'node:child_process';
import { Agent } from '../src/agent.js';
import { normalizeConfig } from '../src/config.js';
import { SOFTWARE } from '../src/convert.js';
import { appleFile, offlineArgs, offlineChoices } from '../src/offline.js';

const film = (o = {}) => ({ durationMs: 7200_000, width: 3840, height: 2160, hdr: true, videoCodec: 'hevc', videoTag: '[0][0][0][0]', pixFmt: 'yuv420p10le', audio: [{ codec: 'truehd', channels: 8 }, { codec: 'ac3', channels: 6 }], ...o });

test('keeps the picture when Apple devices play it, and only converts sound they do not', () => {
  const args = offlineArgs({ file: 'x.mkv', out: 'y', info: film(), quality: 'original' }).join(' ');
  assert.match(args, /-c:v copy -tag:v hvc1 -c:a:0 aac -ac:a:0 6 -b:a:0 448k -c:a:1 copy/);
  assert.doesNotMatch(args, /-vf/);
  const small = offlineArgs({ file: 'x.mkv', out: 'y', info: film(), quality: '720', encoder: SOFTWARE, tonemap: true }).join(' ');
  assert.match(small, /-vf \S*tonemap\S* -c:v libx264 .*-c:a:0 aac -ac:a:0 2 -b:a:0 160k/);
});

test('offers what makes sense for the file', () => {
  const ids = (info, file, size) => offlineChoices(info, file, size).map((c) => c.id);
  assert.deepEqual(ids(film(), 'x.mkv', 24e9), ['original', '1080', '720', '480']);
  // A 3 GB file wouldn't get smaller at 1080p.
  assert.deepEqual(ids(film({ width: 1920, height: 1080 }), 'x.mkv', 3.2e9), ['original', '480']);
  // Pictures Apple devices can't play: always converted.
  assert.deepEqual(ids(film({ videoCodec: 'vc1', pixFmt: 'yuv420p', width: 1920, height: 1080 }), 'x.mkv', 3e9), ['1080', '720', '480']);
  assert.deepEqual(ids(film({ videoCodec: 'h264', pixFmt: 'yuv420p10le', width: 640, height: 360 }), 'x.mkv', 1e8), ['480']);
  const plain = { videoCodec: 'h264', videoTag: 'avc1', pixFmt: 'yuv420p', audio: [{ codec: 'aac' }] };
  assert.equal(appleFile(film(plain), 'a.MP4'), true);
  assert.equal(appleFile(film(plain), 'a.mkv'), false);
  assert.equal(appleFile(film({ ...plain, videoCodec: 'hevc', videoTag: 'hev1' }), 'a.mp4'), false);
  assert.equal(appleFile(film({ ...plain, audio: [{ codec: 'dts' }] }), 'a.mp4'), false);
});

const haveFfmpeg = spawnSync('ffmpeg', ['-version']).status === 0;

test('prepares copies, serves them in parts, and tidies up', { skip: !haveFfmpeg && 'ffmpeg not installed', timeout: 120_000 }, async () => {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'signal-offline-'));
  const dir = path.join(tmp, 'Movies');
  fs.mkdirSync(dir);
  const srt = path.join(tmp, 's.srt');
  fs.writeFileSync(srt, '1\n00:00:01,000 --> 00:00:03,000\nHello there\n');
  const make = (name, d, v, a) => execFileSync('ffmpeg', ['-v', 'error', '-f', 'lavfi', '-i', `testsrc2=s=1280x720:r=24:d=${d}`, '-f', 'lavfi', '-i', `sine=f=440:d=${d}`, ...(name.endsWith('mkv') ? ['-i', srt, '-map', '0:v', '-map', '1:a', '-map', '2:s'] : []), ...v, ...a, path.join(dir, name)]);
  make('Low Orbit (2025).mkv', 20, ['-c:v', 'libx264', '-preset', 'ultrafast', '-b:v', '9M', '-pix_fmt', 'yuv420p'], ['-c:a', 'flac', '-c:s', 'srt', '-metadata:s:s:0', 'language=eng']);
  make('Small Hours (2016).mp4', 3, ['-c:v', 'libx264', '-preset', 'ultrafast', '-pix_fmt', 'yuv420p'], ['-c:a', 'aac']);
  const songs = path.join(tmp, 'Music');
  fs.mkdirSync(songs);
  execFileSync('ffmpeg', ['-v', 'error', '-f', 'lavfi', '-i', 'sine=f=440:d=2', '-c:a', 'libvorbis', path.join(songs, 'a.ogg')]);
  const agent = new Agent(normalizeConfig({ name: 'T', port: 0, dataDir: path.join(tmp, 'data'), libraries: [{ id: 'l', name: 'Movies', type: 'movies', path: dir }, { id: 'm', name: 'Music', type: 'music', path: songs }] }, tmp),
    { mdns: false, watch: false, periodic: false, logFile: false, quiet: true });
  try {
    const port = await agent.start({ port: 0, host: '127.0.0.1' });
    await agent.initialScan;
    const base = `http://127.0.0.1:${port}/api`;
    const pair = async () => {
      const { requestId, code } = await (await fetch(`${base}/pair/start`, { method: 'POST', body: '{"deviceName":"x"}' })).json();
      agent.approvePairing(code);
      const { token } = await (await fetch(`${base}/pair/status/${requestId}`)).json();
      return (p, o = {}) => fetch(base + p, { ...o, headers: { Authorization: `Bearer ${token}`, ...o.headers } });
    };
    const [phone, tablet] = [await pair(), await pair()];
    const movies = agent.catalog.getCatalog().movies;
    const orbit = movies.find((m) => m.title === 'Low Orbit').id;
    const hours = movies.find((m) => m.title === 'Small Hours').id;
    const status = async (id, q) => (await phone(`/offline/${id}/status?q=${q}`)).json();
    const folder = path.join(tmp, 'data', 'offline');
    const probe = (buf) => {
      const f = path.join(tmp, 'got.mp4');
      fs.writeFileSync(f, buf);
      return JSON.parse(execFileSync('ffprobe', ['-v', 'error', '-print_format', 'json', '-show_format', '-show_streams', f]));
    };

    assert.equal((await fetch(`${base}/offline/${orbit}`)).status, 401);
    const { choices } = await (await phone(`/offline/${orbit}`)).json();
    assert.deepEqual(choices.map((c) => c.id), ['original', '720', '480']);
    assert.equal((await status(orbit, '480')).state, 'none');
    assert.equal((await phone(`/offline/${orbit}/file?q=9000`)).status, 409);

    // Both at once: the second waits for the first, and each answer comes when its copy is ready.
    const [a, b] = await Promise.all([phone(`/offline/${orbit}/file?q=original`), phone(`/offline/${orbit}/file?q=480`)]);
    assert.equal(a.status, 200);
    assert.equal(a.headers.get('content-type'), 'video/mp4');
    const whole = Buffer.from(await a.arrayBuffer());
    assert.equal(whole.length, Number(a.headers.get('content-length')));
    const kept = probe(whole);
    assert.deepEqual(kept.streams.map((s) => s.codec_name), ['h264', 'aac', 'mov_text']);
    assert.equal(kept.streams[2].tags.language, 'eng');
    assert.equal(kept.streams[0].width, 1280);
    assert.ok(Math.abs(Number(kept.format.duration) - 20) < 0.3);
    assert.equal(probe(Buffer.from(await b.arrayBuffer())).streams[0].width, 854);
    assert.equal((await status(orbit, '480')).state, 'ready');

    // A broken-off download carries on.
    const rest = await phone(`/offline/${orbit}/file?q=original`, { headers: { Range: 'bytes=1000-', 'If-Range': a.headers.get('etag') } });
    assert.equal(rest.status, 206);
    assert.ok(Buffer.from(await rest.arrayBuffer()).equals(whole.subarray(1000)));

    // Kept while another device still wants it.
    await (await tablet(`/offline/${orbit}/file?q=original`)).arrayBuffer();
    await phone(`/offline/${orbit}/done?q=original`, { method: 'POST' });
    assert.equal((await status(orbit, 'original')).state, 'ready');
    await tablet(`/offline/${orbit}/done?q=original`, { method: 'POST' });
    await phone(`/offline/${orbit}/done?q=480`, { method: 'POST' });
    assert.equal((await status(orbit, 'original')).state, 'none');
    assert.deepEqual(fs.readdirSync(folder), []);

    // A file that already plays is sent as it is, and never deleted.
    const source = path.join(dir, 'Small Hours (2016).mp4');
    assert.ok(Buffer.from(await (await phone(`/offline/${hours}/file?q=original`)).arrayBuffer()).equals(fs.readFileSync(source)));
    await phone(`/offline/${hours}/done?q=original`, { method: 'POST' });
    assert.ok(fs.existsSync(source));

    // Cancelled while it's being made: nothing is left behind.
    const stop = new AbortController();
    const going = phone(`/offline/${orbit}/file?q=720`, { signal: stop.signal }).catch(() => null);
    while (!['preparing', 'ready'].includes((await status(orbit, '720')).state)) await new Promise((r) => setTimeout(r, 20));
    stop.abort();
    await going;
    await phone(`/offline/${orbit}/done?q=720`, { method: 'POST' });
    await new Promise((r) => setTimeout(r, 500));
    assert.deepEqual(fs.readdirSync(folder), []);

    // Nobody waiting any more: given up after a while, a finished copy after two days.
    await (await phone(`/offline/${orbit}/file?q=original`)).arrayBuffer();
    await agent.offline.sweep(Date.now() + 3600_000);
    assert.equal(fs.readdirSync(folder).length, 1);
    await agent.offline.sweep(Date.now() + 49 * 3600_000);
    assert.deepEqual(fs.readdirSync(folder), []);

    // Ogg becomes something an iPhone plays.
    const song = agent.catalog.getCatalog().tracks[0].id;
    const flac = await phone(`/download/${song}?quality=apple`);
    assert.equal(flac.headers.get('x-signal-quality'), '16-44');
    assert.equal(Buffer.from(await flac.arrayBuffer()).toString('latin1', 0, 4), 'fLaC');

    // Progress from a flight doesn't undo what was watched since.
    const send = async (body) => (await phone('/progress', { method: 'POST', body: JSON.stringify({ id: orbit, watched: false, ...body }) })).json();
    const place = () => agent.catalog.getCatalog().movies.find((m) => m.id === orbit).viewOffsetMs;
    const now = Date.now();
    await send({ positionMs: 9000, at: now - 60_000 });
    assert.equal(place(), 9000);
    assert.equal((await send({ positionMs: 4000, at: now - 120_000 })).newer, true);
    assert.equal(place(), 9000);
    await send({ positionMs: 12_000 });
    assert.equal(place(), 12_000);
  } finally {
    await agent.stop();
    fs.rmSync(tmp, { recursive: true, force: true });
  }
});
