import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync, spawnSync } from 'node:child_process';
import { Agent } from '../src/agent.js';
import { normalizeConfig } from '../src/config.js';
import { describeVideo, ffmpegArgs, playlist, qualitiesFor, segmentLengths } from '../src/convert.js';

test('segments cover the whole video and a tiny tail joins the last one', () => {
  assert.deepEqual(segmentLengths(10_000), [4, 4, 2]);
  assert.deepEqual(segmentLengths(8_500), [4, 4.5]);
  assert.equal(segmentLengths(1000).length, 1);
  const p = playlist(10_000, 'q=720&token=x', 9);
  assert.match(p, /init\.mp4\?q=720&token=x&s=2/);
  assert.match(p, /#EXTINF:2\.000,\n2\.m4s\?q=720&token=x\n#EXT-X-ENDLIST/);
});

test('qualities never go above the file', () => {
  const ids = (width, height) => qualitiesFor({ width, height }).map((q) => q.id);
  assert.deepEqual(ids(3840, 2160), ['1080', '720', '480']);
  assert.deepEqual(ids(1920, 800), ['1080', '720', '480']);
  assert.deepEqual(ids(1280, 720), ['720', '480']);
  assert.deepEqual(ids(640, 360), ['480']);
});

test('knows what a browser plays without converting', () => {
  const j = (format, v, a) => describeVideo({ format: { format_name: format, duration: '60' }, streams: [{ codec_type: 'video', ...v }, { codec_type: 'audio', ...a }] });
  assert.equal(j('mov,mp4,m4a', { codec_name: 'h264', pix_fmt: 'yuv420p' }, { codec_name: 'aac' }).webSafe, true);
  assert.equal(j('matroska,webm', { codec_name: 'h264', pix_fmt: 'yuv420p' }, { codec_name: 'aac' }).webSafe, false);
  assert.equal(j('mov,mp4', { codec_name: 'hevc', pix_fmt: 'yuv420p10le' }, { codec_name: 'aac' }).webSafe, false);
  assert.equal(j('mov,mp4', { codec_name: 'h264', pix_fmt: 'yuv420p' }, { codec_name: 'eac3' }).webSafe, false);
  const hdr = j('matroska,webm', { codec_name: 'hevc', color_transfer: 'smpte2084' }, { codec_name: 'truehd', channels: 8, tags: { language: 'eng' } });
  assert.equal(hdr.hdr, true);
  assert.equal(hdr.audio[0].label, 'English · 7.1');
  const args = (info, tonemap) => ffmpegArgs({ file: 'x', info, quality: '720', audio: 0, startSec: 0, encoder: { name: 'libx264', args: [] }, tonemap, hwDecode: false }).join(' ');
  assert.match(args(hdr, true), /tonemap=tonemap=hable/);
  assert.doesNotMatch(args({ ...hdr, hdr: false }, true), /tonemap/);
});

const haveFfmpeg = spawnSync('ffmpeg', ['-version']).status === 0;

test('converts on demand, in any order, into one continuous video', { skip: !haveFfmpeg && 'ffmpeg not installed', timeout: 120_000 }, async () => {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'signal-convert-'));
  const dir = path.join(tmp, 'Movies');
  fs.mkdirSync(dir);
  const srt = path.join(tmp, 's.srt');
  fs.writeFileSync(srt, '1\n00:00:01,000 --> 00:00:03,000\nHello there\n');
  // HEVC would need an encoder; MPEG-4 + AC3 in MKV is just as unplayable in a browser. 23.976 fps on purpose.
  execFileSync('ffmpeg', ['-v', 'error', '-f', 'lavfi', '-i', 'testsrc2=s=1280x534:r=24000/1001:d=62.5', '-f', 'lavfi', '-i', 'sine=f=440:d=62.5', '-f', 'lavfi', '-i', 'sine=f=880:d=62.5', '-i', srt,
    '-map', '0:v', '-map', '1:a', '-map', '2:a', '-map', '3:s', '-c:v', 'mpeg4', '-q:v', '5', '-c:a', 'ac3', '-c:s', 'srt', '-metadata:s:a:0', 'language=eng', '-metadata:s:a:1', 'language=spa', '-metadata:s:s:0', 'language=eng',
    path.join(dir, 'Low Orbit (2025).mkv')]);
  const agent = new Agent(normalizeConfig({ name: 'T', port: 0, dataDir: path.join(tmp, 'data'), libraries: [{ id: 'l', name: 'Movies', type: 'movies', path: dir }] }, tmp),
    { mdns: false, watch: false, periodic: false, logFile: false, quiet: true });
  try {
    const port = await agent.start({ port: 0, host: '127.0.0.1' });
    await agent.initialScan;
    const base = `http://127.0.0.1:${port}`;
    const { requestId, code } = await (await fetch(`${base}/api/pair/start`, { method: 'POST', body: '{"deviceName":"x"}' })).json();
    agent.approvePairing(code);
    const { token } = await (await fetch(`${base}/api/pair/status/${requestId}`)).json();
    const auth = { headers: { Authorization: `Bearer ${token}` } };
    const id = agent.catalog.getCatalog().movies[0].id;

    const info = await (await fetch(`${base}/api/play/${id}`, auth)).json();
    assert.equal(info.canConvert, true);
    assert.equal(info.webSafe, false);
    assert.deepEqual(info.audio.map((a) => a.language), ['eng', 'spa']);
    assert.equal((await fetch(`${base}/api/hls/${id}/index.m3u8`)).status, 401);
    assert.equal((await fetch(`${base}/api/hls/${id}/index.m3u8?q=9000`, auth)).status, 404);
    assert.match(await (await fetch(base + info.subtitles[0].url, auth)).text(), /WEBVTT[\s\S]*Hello there/);

    const url = `${base}/api/hls/${id}/index.m3u8?q=480&a=1&token=${token}&start=30`;
    const m3u8 = await (await fetch(url)).text();
    const get = async (u) => { const r = await fetch(new URL(u, url)); assert.equal(r.status, 200, u); assert.equal(r.headers.get('access-control-allow-origin'), '*'); return Buffer.from(await r.arrayBuffer()); };
    const init = await get(/URI="([^"]+)"/.exec(m3u8)[1]);
    const names = m3u8.split('\n').filter((l) => /^\d+\.m4s/.test(l));
    assert.equal(names.length, 16);
    // Resume in the middle, play on, jump back to the start, then to the end: each jump restarts ffmpeg.
    const got = new Map();
    for (const n of [7, 8, 9, 0, 1, 2, 3, 4, 5, 6, 14, 15, 10, 11, 12, 13]) got.set(n, await get(names[n]));
    const out = path.join(tmp, 'joined.mp4');
    fs.writeFileSync(out, Buffer.concat([init, ...[...got.keys()].sort((a, b) => a - b).map((n) => got.get(n))]));
    const probe = (sel) => execFileSync('ffprobe', ['-v', 'error', '-select_streams', sel, '-show_entries', 'packet=pts_time', '-of', 'csv=p=0', out]).toString().trim().split('\n').map(parseFloat);
    const v = probe('v:0');
    assert.ok(Math.abs(v.length - 62.5 * 24000 / 1001) <= 3, `${v.length} frames`);
    for (let i = 1; i < v.length; i++) assert.ok(v[i] > v[i - 1] && v[i] - v[i - 1] < 0.1, `jump at ${v[i - 1]} → ${v[i]}`);
    const a = probe('a:0');
    for (let i = 1; i < a.length; i++) assert.ok(a[i] - a[i - 1] < 0.08, `audio gap at ${a[i - 1]} → ${a[i]}`);
    assert.ok(Math.abs(a.at(-1) - 62.5) < 0.3, `audio ends at ${a.at(-1)}`);
    const decode = spawnSync('ffmpeg', ['-v', 'error', '-i', out, '-f', 'null', '-']);
    assert.equal(decode.stderr.toString().replace(/.*non monotonically.*\n/g, '').trim(), '');
    const size = JSON.parse(execFileSync('ffprobe', ['-v', 'error', '-show_streams', '-of', 'json', out])).streams[0];
    assert.equal(`${size.codec_name} ${size.width}x${size.height}`, 'h264 854x356');
  } finally {
    await agent.stop();
    fs.rmSync(tmp, { recursive: true, force: true });
  }
});
