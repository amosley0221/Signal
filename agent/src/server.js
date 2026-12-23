// HTTP server (node:http only) implementing docs/API.md plus the localhost-only admin page.
import http from 'node:http';
import fs from 'node:fs';
import fsp from 'node:fs/promises';
import path from 'node:path';
import zlib from 'node:zlib';
import { promisify } from 'node:util';
import { spawn } from 'node:child_process';
import { parseRange } from './range.js';
import { suggestArtists } from './suggest.js';
import { mimeFor, hasExecutable, tool } from './util.js';
import { isLosslessCodec } from './media.js';
import { adminPage } from './admin.js';
import { validateSetup, saveSetup } from './config.js';
import { Plex } from './plex.js';
import { PlexImages, IMAGE_WIDTHS, fetchTmdbImage } from './images.js';
import { listFolders } from './desktop.js';
import { webFile, WEB_HEADERS } from './webapp.js';
import { Converter, QUALITIES, playlist, qualitiesFor } from './convert.js';
import { offlineChoices } from './offline.js';

const MAX_JSON = 1024 * 1024;

function sendJson(req, res, status, obj) {
  const body = Buffer.from(JSON.stringify(obj));
  const headers = { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' };
  if (body.length > 8192 && /\bgzip\b/.test(req.headers['accept-encoding'] || '')) {
    const gz = zlib.gzipSync(body);
    res.writeHead(status, { ...headers, 'Content-Encoding': 'gzip', 'Content-Length': gz.length, Vary: 'Accept-Encoding' });
    res.end(req.method === 'HEAD' ? undefined : gz);
    return;
  }
  res.writeHead(status, { ...headers, 'Content-Length': body.length });
  res.end(req.method === 'HEAD' ? undefined : body);
}

const gzip = promisify(zlib.gzip);
const notFound = (req, res) => sendJson(req, res, 404, { error: 'not_found' });
const badRequest = (req, res) => sendJson(req, res, 400, { error: 'bad_request' });

async function readJson(req) {
  const chunks = [];
  let size = 0;
  for await (const c of req) {
    size += c.length;
    if (size > MAX_JSON) throw Object.assign(new Error('too large'), { status: 413 });
    chunks.push(c);
  }
  if (!size) return {};
  try {
    const v = JSON.parse(Buffer.concat(chunks).toString('utf8'));
    return v && typeof v === 'object' ? v : {};
  } catch {
    throw Object.assign(new Error('bad json'), { status: 400 });
  }
}

function contentDisposition(name) {
  const ascii = name.replace(/[^\x20-\x7e]/g, '_').replace(/["\\]/g, '_');
  return `attachment; filename="${ascii}"; filename*=UTF-8''${encodeURIComponent(name)}`;
}

/** Serve a file with Range / 206 support. */
export async function sendFile(req, res, abs, { contentType, headers = {} } = {}) {
  let st;
  try {
    st = await fsp.stat(abs);
  } catch {
    return notFound(req, res);
  }
  const size = st.size;
  const etag = `"${size.toString(16)}-${Math.round(st.mtimeMs).toString(16)}"`;
  const base = {
    'Content-Type': contentType || mimeFor(abs),
    'Accept-Ranges': 'bytes',
    'Last-Modified': st.mtime.toUTCString(),
    ETag: etag,
    ...headers,
  };
  let range = parseRange(req.headers.range, size);
  const ifRange = req.headers['if-range'];
  if (range && ifRange && ifRange !== etag && ifRange !== base['Last-Modified']) range = null;
  if (range === 'unsatisfiable') {
    res.writeHead(416, { ...base, 'Content-Range': `bytes */${size}`, 'Content-Length': 0 });
    return res.end();
  }
  let start = 0;
  let end = size - 1;
  if (range) {
    ({ start, end } = range);
    res.writeHead(206, { ...base, 'Content-Range': `bytes ${start}-${end}/${size}`, 'Content-Length': end - start + 1 });
  } else {
    res.writeHead(200, { ...base, 'Content-Length': size });
  }
  if (req.method === 'HEAD' || size === 0) return res.end();
  // Big reads (1 MB) keep a movie flowing on a busy hard drive; the default 64 KB means many more seeks.
  const stream = fs.createReadStream(abs, { start, end, highWaterMark: 1024 * 1024 });
  stream.on('error', () => res.destroy());
  res.on('close', () => stream.destroy());
  stream.pipe(res);
}

const isLocal = (req) => {
  const a = req.socket.remoteAddress || '';
  return a === '127.0.0.1' || a === '::1' || a === '::ffff:127.0.0.1';
};
const localHost = (req) => /^(localhost|127\.0\.0\.1|\[::1\])(:\d+)?$/i.test(req.headers.host || '');

/**
 * @param {import('./agent.js').Agent} agent
 */
export function createServer(agent) {
  const { state, activity } = agent;
  // agent.catalog is replaced when settings are saved, so always read it through the agent.

  const routes = [];
  const route = (method, pattern, handler, { auth = true } = {}) => {
    const keys = [];
    const re = new RegExp(`^${pattern.replace(/:(\w+)/g, (_, k) => { keys.push(k); return '([^/]+)'; })}$`);
    routes.push({ method, re, keys, handler, auth });
  };

  // ---- public ----
  route('GET', '/api/info', (req, res) => sendJson(req, res, 200, agent.info()), { auth: false });

  route('POST', '/api/pair/start', async (req, res) => {
    const body = await readJson(req);
    if (state.pendingPairs().length >= 20) return sendJson(req, res, 429, { error: 'too_many_requests' });
    const r = state.startPair(body.deviceName, req.socket.remoteAddress);
    sendJson(req, res, 200, { requestId: r.id, code: r.code });
  }, { auth: false });

  route('GET', '/api/pair/status/:id', (req, res, p) => sendJson(req, res, 200, state.pairStatus(p.id)), { auth: false });

  // ---- web app (its files hold nothing private; the library still needs pairing) ----
  const sendWeb = (req, res, p) => {
    const f = webFile(p.file || 'index.html');
    if (!f) return notFound(req, res);
    res.writeHead(200, { ...WEB_HEADERS, 'Content-Type': f.type, 'Content-Length': f.data.length });
    return res.end(f.data);
  };
  route('GET', '/app', sendWeb, { auth: false });
  route('GET', '/app/', sendWeb, { auth: false });
  route('GET', '/app/:file', sendWeb, { auth: false });

  // ---- Signal's own movie & TV details (TMDB) ----
  route('GET', '/api/metadata', (req, res) => sendJson(req, res, 200, agent.metadataSettings()));
  route('POST', '/api/metadata', async (req, res) => {
    const body = await readJson(req);
    const r = await agent.setMetadata({ tmdbKey: body.tmdbKey, prefer: body.prefer });
    sendJson(req, res, r.ok ? 200 : 400, r);
  });
  // "Fix match": search TMDB, then pin a result to a movie or show.
  route('GET', '/api/match/search', async (req, res, p, q) => {
    if (!agent.tmdb) return sendJson(req, res, 409, { error: 'no_tmdb', message: 'Add a TMDB key first.' });
    try {
      const kind = q.get('kind') === 'tv' ? 'tv' : 'movie';
      sendJson(req, res, 200, await agent.tmdb.search(kind, q.get('q') || '', Number(q.get('year')) || undefined));
    } catch (e) {
      sendJson(req, res, 502, { error: 'tmdb', message: e.message });
    }
  });
  route('POST', '/api/match/:id', async (req, res, p) => {
    const it = agent.catalog.get(p.id);
    if (!it || (it.type !== 'movie' && it.type !== 'show')) return notFound(req, res);
    if (!agent.tmdb) return sendJson(req, res, 409, { error: 'no_tmdb', message: 'Add a TMDB key first.' });
    const body = await readJson(req);
    const kind = it.type === 'show' ? 'tv' : 'movie';
    const tmdbId = body.tmdbId ? Number(body.tmdbId) : null;
    try {
      if (tmdbId) await agent.tmdb.load(kind, tmdbId);
    } catch (e) {
      return sendJson(req, res, 502, { error: 'tmdb', message: e.message });
    }
    agent.state.setMatch(p.id, tmdbId ? { tmdbId, kind } : null);
    agent.catalog.dirty = true;
    sendJson(req, res, 200, { ok: true });
  });

  // A paired phone can approve a new device (e.g. a tablet) when nobody is at the PC. Both screens show the same code.
  route('GET', '/api/pair/pending', (req, res) => sendJson(req, res, 200, state.pendingPairs()));
  route('POST', '/api/pair/:id/approve', (req, res, p) => {
    const r = agent.approvePairing(p.id);
    if (r) agent.log(`[pair] approved from a paired device: ${p.id}`);
    sendJson(req, res, r ? 200 : 404, r ? { ok: true } : { error: 'not_found' });
  });
  route('POST', '/api/pair/:id/deny', (req, res, p) => {
    const r = agent.denyPairing(p.id);
    sendJson(req, res, r ? 200 : 404, r ? { ok: true } : { error: 'not_found' });
  });

  // ---- authenticated ----
  route('GET', '/api/libraries', (req, res) => sendJson(req, res, 200, agent.catalog.getLibraries()));
  // The catalogue can be many MB: serialize and gzip it once per build (asynchronously), not on every request,
  // so the agent keeps answering while a big library scans.
  let catalogBody = null;
  route('GET', '/api/catalog', async (req, res) => {
    const cat = agent.catalog.getCatalog();
    if (catalogBody?.cat !== cat) {
      const body = Buffer.from(JSON.stringify(cat));
      catalogBody = { cat, body, gz: await gzip(body) };
    }
    const headers = { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' };
    const useGz = /\bgzip\b/.test(req.headers['accept-encoding'] || '');
    const out = useGz ? catalogBody.gz : catalogBody.body;
    res.writeHead(200, { ...headers, 'Content-Length': out.length, ...(useGz ? { 'Content-Encoding': 'gzip', Vary: 'Accept-Encoding' } : {}) });
    res.end(req.method === 'HEAD' ? undefined : out);
  });
  route('GET', '/api/activity', (req, res) => sendJson(req, res, 200, activity.list()));

  route('POST', '/api/rescan', (req, res) => {
    agent.catalog.scan('requested by app').catch(() => {});
    sendJson(req, res, 200, { ok: true });
  });

  const streamHandler = (req, res, p) => {
    const it = agent.catalog.get(p.id);
    if (!it || it.type === 'show') return notFound(req, res);
    // Tell the scanner a song is playing so it backs off the disk until the response ends.
    if (req.method === 'GET' && agent.catalog.streamStarted) {
      agent.catalog.streamStarted();
      res.once('close', () => agent.catalog.streamEnded());
    }
    return sendFile(req, res, it.abs);
  };
  route('GET', '/api/stream/:id', streamHandler);
  route('HEAD', '/api/stream/:id', streamHandler);

  const downloadHandler = async (req, res, p, q) => {
    const it = agent.catalog.get(p.id);
    if (!it || it.type === 'show') return notFound(req, res);
    const name = path.basename(it.abs);
    const quality = q.get('quality') || 'original';
    // iPhones can't play Ogg at all, so "apple" makes those FLAC and leaves everything else alone.
    const ogg = quality === 'apple' && /\.(ogg|opus)$/i.test(it.abs);
    if ((quality === '16-44' || ogg) && it.type === 'track') {
      const m = it.entry.meta || {};
      const lossless = isLosslessCodec(m.codec) || /\.(wav|flac|aiff?)$/i.test(it.abs);
      const alreadySmall = m.codec === 'FLAC' && (m.bitDepth || 16) <= 16 && (m.sampleRate || 44100) <= 44100;
      if ((ogg || (lossless && !alreadySmall)) && (await hasExecutable('ffmpeg'))) {
        const outName = `${path.basename(name, path.extname(name))}.flac`;
        res.writeHead(200, {
          'Content-Type': 'audio/flac',
          'Content-Disposition': contentDisposition(outName),
          'X-Signal-Quality': '16-44',
          'Accept-Ranges': 'none',
          'Cache-Control': 'no-store',
        });
        if (req.method === 'HEAD') return res.end();
        const ff = spawn(tool('ffmpeg'), ['-v', 'error', '-nostdin', '-i', it.abs, '-map', '0:a:0', '-map_metadata', '0', '-c:a', 'flac', '-sample_fmt', 's16', '-ar', '44100', '-f', 'flac', 'pipe:1'], { windowsHide: true });
        ff.stdout.pipe(res);
        ff.on('error', () => res.destroy());
        ff.on('exit', (code) => { if (code !== 0) res.destroy(); });
        res.on('close', () => { if (ff.exitCode == null) ff.kill('SIGKILL'); });
        return undefined;
      }
    }
    return sendFile(req, res, it.abs, { headers: { 'Content-Disposition': contentDisposition(name), ...(quality !== 'original' ? { 'X-Signal-Quality': 'original' } : {}) } });
  };
  route('GET', '/api/download/:id', downloadHandler);
  route('HEAD', '/api/download/:id', downloadHandler);

  let plexImages = null;
  let tmdbImages = null;
  route('GET', '/api/art/:id', async (req, res, p, q) => {
    const a = await agent.catalog.art(p.id, q.get('kind') || 'cover');
    if (!a) return notFound(req, res);
    // Versioned URLs (?v=<file mtime>) never change content, so phones may keep them for good.
    const cache = q.get('v') ? 'public, max-age=31536000, immutable' : 'max-age=86400';
    if (a.data) {
      res.writeHead(200, { 'Content-Type': a.mime, 'Content-Length': a.data.length, 'Cache-Control': cache });
      return res.end(a.data);
    }
    if (a.plex) {
      try {
        const width = IMAGE_WIDTHS[q.get('kind') || 'cover'] || 0;
        let img;
        if (String(a.plex).startsWith('tmdb:')) {
          tmdbImages ||= new PlexImages(null, path.join(agent.config.dataDir, 'tmdb-images'), { fetchImage: (p2, w) => fetchTmdbImage(p2, w) });
          img = await tmdbImages.get(a.plex, width);
        } else {
          if (!plexImages || plexImages.plex !== agent.plex) plexImages = new PlexImages(agent.plex, path.join(agent.config.dataDir, 'plex-images'));
          img = await plexImages.get(a.plex, width);
        }
        // Plex picture paths change when the picture does, so a fetched one never goes stale.
        res.writeHead(200, { 'Content-Type': img.mime, 'Content-Length': img.data.length, 'Cache-Control': 'public, max-age=31536000, immutable' });
        return res.end(img.data);
      } catch {
        return notFound(req, res);
      }
    }
    return sendFile(req, res, a.file, { headers: { 'Cache-Control': cache } });
  });

  // ---- converting video while it plays (src/convert.js) ----
  // Cast receivers are web pages, so they may only read these with CORS allowed. Every address still needs the token.
  const CORS = { 'Access-Control-Allow-Origin': '*' };
  const VIDEO = new Set(['movie', 'episode', 'video']);
  const videoItem = (id) => { const it = agent.catalog.get(id); return it && VIDEO.has(it.type) ? it : null; };
  const versionOf = (it) => String(it.entry?.mtimeMs ?? it.entry?.mtime ?? '');
  route('GET', '/api/play/:id', async (req, res, p) => {
    const it = videoItem(p.id);
    if (!it) return notFound(req, res);
    if (!(await Converter.available())) return sendJson(req, res, 200, { canConvert: false });
    try {
      const { sar, pixFmt, videoTag, subtitles, ...info } = await agent.converter.info(it.abs, versionOf(it));
      return sendJson(req, res, 200, {
        canConvert: info.durationMs > 0 && !!info.videoCodec, ...info, container: path.extname(it.abs).slice(1).toUpperCase(), qualities: qualitiesFor(info),
        subtitles: subtitles.map((s) => ({ ...s, url: `/api/subtitle/${encodeURIComponent(p.id)}/${s.id}` })),
      });
    } catch (e) {
      agent.log(`[convert] can't read ${path.basename(it.abs)}: ${e.message}`);
      return sendJson(req, res, 200, { canConvert: false });
    }
  });
  route('GET', '/api/hls/:id/:part', async (req, res, p, q) => {
    const it = videoItem(p.id);
    const quality = q.get('q') || '720';
    const audio = Math.max(0, Number.parseInt(q.get('a') || '0', 10) || 0);
    if (!it || !Object.hasOwn(QUALITIES, quality)) return notFound(req, res);
    if (!(await Converter.available())) return sendJson(req, res, 409, { error: 'no_ffmpeg' });
    if (p.part === 'index.m3u8') {
      const info = await agent.converter.info(it.abs, versionOf(it));
      if (!info.durationMs) return sendJson(req, res, 409, { error: 'unreadable' });
      const token = /^Bearer\s+(.+)$/i.exec(req.headers.authorization || '')?.[1]?.trim() || q.get('token');
      const body = Buffer.from(playlist(info.durationMs, `q=${quality}&a=${audio}&token=${encodeURIComponent(token)}`, Number(q.get('start')) || 0));
      res.writeHead(200, { ...CORS, 'Content-Type': 'application/vnd.apple.mpegurl', 'Content-Length': body.length, 'Cache-Control': 'no-store' });
      return res.end(body);
    }
    const seg = /^(\d+)\.m4s$/.exec(p.part);
    if (!seg && p.part !== 'init.mp4') return notFound(req, res);
    const gone = new AbortController();
    res.once('close', () => gone.abort());
    let body;
    try {
      const s = await agent.converter.session({ owner: req.device.id, file: it.abs, version: versionOf(it), quality, audio });
      body = seg ? await s.getSegment(Number(seg[1]), gone.signal) : await s.getInit(Number(q.get('s')) || 0, gone.signal);
    } catch (e) {
      if (gone.signal.aborted) return undefined;
      agent.log(`[convert] ${path.basename(it.abs)}: ${e.message}`);
      return sendJson(req, res, 500, { error: 'convert_failed', message: e.message });
    }
    if (!body) return notFound(req, res);
    res.writeHead(200, { ...CORS, 'Content-Type': 'video/mp4', 'Content-Length': body.length, 'Cache-Control': 'no-store' });
    return res.end(body);
  });

  // ---- finished copies for watching offline on Apple devices (src/offline.js) ----
  route('GET', '/api/offline/:id', async (req, res, p) => {
    const it = videoItem(p.id);
    if (!it) return notFound(req, res);
    if (!(await Converter.available())) return sendJson(req, res, 409, { error: 'no_ffmpeg', message: 'The PC is still setting up its video converter. Try again in a few minutes.' });
    try {
      const info = await agent.converter.info(it.abs, versionOf(it));
      const choices = info.durationMs && info.videoCodec ? offlineChoices(info, it.abs, (await fsp.stat(it.abs)).size) : [];
      if (choices.length) return sendJson(req, res, 200, { choices });
    } catch (e) { agent.log(`[offline] can't read ${path.basename(it.abs)}: ${e.message}`); }
    return sendJson(req, res, 409, { error: 'unreadable', message: "The PC can't read this video." });
  });
  const offlineRequest = (req, p, q, ask) => {
    const it = videoItem(p.id);
    return it && { file: it.abs, version: versionOf(it), quality: q.get('q') || 'original', owner: req.device.id, ask };
  };
  route('GET', '/api/offline/:id/status', async (req, res, p, q) => {
    const r = offlineRequest(req, p, q, false);
    if (!r) return notFound(req, res);
    const j = await agent.offline.job(r).catch(() => null);
    return sendJson(req, res, 200, j ? { state: j.state, progress: Math.round(j.progress * 1000) / 1000, bytes: j.size, error: j.error } : { state: 'none', progress: 0, bytes: 0, error: null });
  });
  route('GET', '/api/offline/:id/file', async (req, res, p, q) => {
    const r = offlineRequest(req, p, q, true);
    if (!r) return notFound(req, res);
    if (!(await Converter.available())) return sendJson(req, res, 409, { error: 'no_ffmpeg', message: 'The PC is still setting up its video converter. Try again in a few minutes.' });
    const gone = new AbortController();
    const left = () => gone.abort();
    res.once('close', left);
    let j;
    try {
      j = await agent.offline.ready(await agent.offline.job(r), gone.signal);
    } catch (e) {
      if (gone.signal.aborted) return undefined;
      return sendJson(req, res, 409, { error: e.code || 'failed', message: e.message });
    }
    res.off('close', left);
    agent.catalog.streamStarted();
    res.once('close', () => { j.usedAt = Date.now(); agent.catalog.streamEnded(); });
    return sendFile(req, res, j.out, { contentType: 'video/mp4' });
  });
  route('POST', '/api/offline/:id/done', async (req, res, p, q) => {
    const r = offlineRequest(req, p, q, false);
    if (!r) return notFound(req, res);
    await agent.offline.release(r);
    return sendJson(req, res, 200, { ok: true });
  });

  route('GET', '/api/subtitle/:videoId/:subId', async (req, res, p, q) => {
    const it = videoItem(p.videoId);
    const embedded = /^e(\d+)$/.exec(p.subId);
    if (embedded) {
      if (!it) return notFound(req, res);
      const body = Buffer.from(await agent.converter.subtitle(it.abs, versionOf(it), Number(embedded[1])));
      res.writeHead(200, { ...CORS, 'Content-Type': 'text/vtt; charset=utf-8', 'Content-Length': body.length });
      return res.end(body);
    }
    const f = agent.catalog.subtitle(p.videoId, p.subId);
    if (!f) return notFound(req, res);
    return sendFile(req, res, f);
  });

  route('GET', '/api/lyrics/:id', async (req, res, p) => {
    const l = await agent.catalog.lyrics(p.id);
    if (!l) return notFound(req, res);
    sendJson(req, res, 200, l);
  });

  route('GET', '/api/update', (req, res) => {
    const { current, latest, available, notes, downloading, error } = agent.updater.state();
    sendJson(req, res, 200, { current, latest, available, notes, downloading, error });
  });
  route('POST', '/api/update', async (req, res) => {
    const r = await agent.updater.install();
    sendJson(req, res, r.ok ? 200 : 409, r);
  });

  route('POST', '/api/lyrics/:id', async (req, res, p) => {
    const body = await readJson(req);
    if (typeof body.lrc !== 'string' || !body.lrc.trim()) return sendJson(req, res, 400, { error: 'bad_request' });
    const r = await agent.catalog.saveLyrics(p.id, body.lrc);
    if (!r) return notFound(req, res);
    sendJson(req, res, 200, { ok: true });
  });

  route('POST', '/api/art/:id', async (req, res, p) => {
    const mime = String(req.headers['content-type'] || '');
    if (!/^image\/(jpeg|png)/i.test(mime)) return sendJson(req, res, 400, { error: 'bad_request' });
    const chunks = [];
    let size = 0;
    for await (const c of req) {
      size += c.length;
      if (size > 20 * 1024 * 1024) return sendJson(req, res, 413, { error: 'too_large' });
      chunks.push(c);
    }
    if (!size) return sendJson(req, res, 400, { error: 'bad_request' });
    const r = await agent.catalog.saveCover(p.id, Buffer.concat(chunks), mime);
    if (!r) return notFound(req, res);
    sendJson(req, res, 200, r);
  });

  route('POST', '/api/tags/:id', async (req, res, p) => {
    const body = await readJson(req);
    const r = await agent.catalog.editTags(p.id, body);
    sendJson(req, res, r.status, r.body);
  });

  route('POST', '/api/suggest-artists', async (req, res) => {
    const body = await readJson(req);
    const input = await agent.catalog.suggestInput(String(body.trackId || ''));
    if (!input) return notFound(req, res);
    sendJson(req, res, 200, suggestArtists(input.track, input.all, typeof body.prompt === 'string' ? body.prompt : ''));
  });

  route('POST', '/api/upload', async (req, res, p, q) => {
    const lib = q.get('library');
    const name = q.get('name');
    if (!lib || !name) return badRequest(req, res);
    const r = await agent.catalog.upload(lib, name, req);
    sendJson(req, res, r.status, r.body);
  });

  route('POST', '/api/progress', async (req, res) => {
    const body = await readJson(req);
    if (!body.id) return badRequest(req, res);
    const r = await agent.catalog.progress(body);
    sendJson(req, res, r.status, r.body);
  });

  // ---- admin (localhost only) ----
  const admin = (method, pattern, handler) => route(method, pattern, handler, { auth: 'admin' });
  admin('GET', '/', (req, res) => {
    const html = adminPage();
    res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store', 'X-Frame-Options': 'DENY' });
    res.end(html);
  });
  admin('GET', '/admin/state', (req, res) => sendJson(req, res, 200, agent.adminState()));
  admin('POST', '/admin/pair/:id/approve', (req, res, p) => {
    const r = agent.approvePairing(p.id);
    sendJson(req, res, r ? 200 : 404, r ? { ok: true } : { error: 'not_found' });
  });
  admin('POST', '/admin/pair/:id/deny', (req, res, p) => {
    const r = agent.denyPairing(p.id);
    sendJson(req, res, r ? 200 : 404, r ? { ok: true } : { error: 'not_found' });
  });
  admin('POST', '/admin/devices/:id/revoke', (req, res, p) => {
    const ok = state.revokeDevice(p.id);
    if (ok) agent.log(`[pair] device ${p.id} revoked`);
    sendJson(req, res, ok ? 200 : 404, ok ? { ok: true } : { error: 'not_found' });
  });
  admin('POST', '/admin/rescan', (req, res) => {
    agent.catalog.scan('admin page').catch(() => {});
    sendJson(req, res, 200, { ok: true });
  });
  admin('GET', '/admin/metadata', (req, res) => sendJson(req, res, 200, agent.metadataSettings()));
  admin('POST', '/admin/metadata', async (req, res) => {
    const body = await readJson(req);
    const r = await agent.setMetadata({ tmdbKey: body.tmdbKey, prefer: body.prefer });
    sendJson(req, res, r.ok ? 200 : 400, r);
  });
  admin('GET', '/admin/setup', (req, res) => sendJson(req, res, 200, agent.setupState()));
  admin('POST', '/admin/setup', async (req, res) => {
    const body = await readJson(req);
    const isDir = (p) => { try { return fs.statSync(p).isDirectory(); } catch { return false; } };
    const v = validateSetup(body, { isDir });
    if (!v.ok) return sendJson(req, res, 400, { error: 'invalid', errors: v.errors });
    if (!agent.config.configPath) return sendJson(req, res, 409, { error: 'no_config_file' });
    let cfg;
    try {
      cfg = await saveSetup(agent.config.configPath, v.setup);
    } catch (e) {
      return sendJson(req, res, 500, { error: 'write_failed', errors: [{ field: 'config', message: `Could not save ${agent.config.configPath}: ${e.message}` }] });
    }
    agent.reconfigure(cfg).catch(() => {});
    const plex = v.setup.plex.url && v.setup.plex.token ? await Plex.test(v.setup.plex) : null;
    sendJson(req, res, 200, { ok: true, plex, setup: { ...agent.setupState(), name: cfg.name, libraries: v.setup.libraries, plex: v.setup.plex } });
  });
  // Folder picker for the setup page. Also needs the X-Signal-Admin header (so other web pages can't use it).
  admin('GET', '/admin/browse', async (req, res, p, q) => {
    if (req.headers['x-signal-admin'] !== '1') return sendJson(req, res, 403, { error: 'forbidden' });
    sendJson(req, res, 200, await listFolders(q.get('path') || ''));
  });
  admin('POST', '/admin/startup', async (req, res) => {
    const body = await readJson(req);
    const st = await agent.startup.set(!!body.enabled);
    if (st.ok && st.supported) agent.log(`[startup] Start with Windows ${body.enabled ? 'on' : 'off'} (${st.file})`);
    sendJson(req, res, 200, st);
  });
  // Used by the Windows tray icon (src/tray.ps1). Both also need the X-Signal-Admin header.
  admin('GET', '/admin/tray-state', (req, res) => {
    if (req.headers['x-signal-admin'] !== '1') return sendJson(req, res, 403, { error: 'forbidden' });
    sendJson(req, res, 200, agent.trayState());
  });
  // Self-update: setup page / tray (admin) and the phone app (token).
  admin('GET', '/admin/update', (req, res) => {
    if (req.headers['x-signal-admin'] !== '1') return sendJson(req, res, 403, { error: 'forbidden' });
    sendJson(req, res, 200, agent.updater.state());
  });
  admin('POST', '/admin/update', async (req, res) => {
    const r = await agent.updater.install();
    sendJson(req, res, r.ok ? 200 : 409, r);
  });
  admin('POST', '/admin/quit', (req, res) => {
    res.once('finish', () => setImmediate(() => { agent.quit().catch((e) => agent.log(`[agent] quit failed: ${e.stack || e}`)); }));
    sendJson(req, res, 200, { ok: true });
  });

  const server = http.createServer(async (req, res) => {
    let url;
    try {
      url = new URL(req.url, 'http://x');
    } catch {
      return badRequest(req, res);
    }
    let pathname;
    try {
      pathname = decodeURIComponent(url.pathname);
    } catch {
      return badRequest(req, res);
    }
    let matchedPath = false;
    for (const r of routes) {
      const m = r.re.exec(pathname);
      if (!m) continue;
      matchedPath = true;
      if (r.method !== req.method) continue;
      const params = Object.fromEntries(r.keys.map((k, i) => [k, m[i + 1]]));
      if (r.auth === 'admin') {
        // From another device the plain address opens the web app; the setup page stays on this PC.
        if (pathname === '/' && !(isLocal(req) && localHost(req))) { res.writeHead(302, { Location: '/app', 'Content-Length': 0 }); return res.end(); }
        if (!isLocal(req) || !localHost(req)) return sendJson(req, res, 403, { error: 'forbidden' });
        if (req.method !== 'GET' && req.headers['x-signal-admin'] !== '1') return sendJson(req, res, 403, { error: 'forbidden' });
      } else if (r.auth) {
        const h = req.headers.authorization || '';
        const token = /^Bearer\s+(.+)$/i.exec(h)?.[1]?.trim() || url.searchParams.get('token');
        const dev = state.deviceForToken(token);
        if (!dev) return sendJson(req, res, 401, { error: 'unauthorized' });
        req.device = dev;
      }
      try {
        await r.handler(req, res, params, url.searchParams);
      } catch (e) {
        if (!res.headersSent) sendJson(req, res, e.status || 500, { error: e.status === 400 ? 'bad_request' : e.status === 413 ? 'too_large' : 'internal_error' });
        else res.destroy();
        if (!e.status) agent.log(`[http] ${req.method} ${pathname}: ${e.stack || e.message}`);
      }
      return undefined;
    }
    if (matchedPath) return sendJson(req, res, 405, { error: 'method_not_allowed' });
    return notFound(req, res);
  });
  server.keepAliveTimeout = 65000;
  server.requestTimeout = 0; // uploads/streams can be long
  return server;
}
