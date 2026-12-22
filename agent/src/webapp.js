// The web app: the same library in any browser, served by the agent at /app. Files are in src/web; hls.js plays converted video.
import fs from 'node:fs';
import { createRequire } from 'node:module';

/* global __SIGNAL_WEB__ -- {name: base64} of every file, defined by scripts/build-exe.mjs */
export const WEB_FILES = {
  'index.html': 'text/html; charset=utf-8', 'app.css': 'text/css; charset=utf-8', 'app.js': 'text/javascript; charset=utf-8', 'hls.js': 'text/javascript; charset=utf-8',
  'geist.ttf': 'font/ttf', 'icon.svg': 'image/svg+xml', 'manifest.json': 'application/manifest+json',
};

const cache = new Map();
export function webFile(name) {
  if (!Object.hasOwn(WEB_FILES, name)) return null;
  if (!cache.has(name)) {
    const data = typeof __SIGNAL_WEB__ === 'object' ? Buffer.from(__SIGNAL_WEB__[name], 'base64')
      : fs.readFileSync(name === 'hls.js' ? createRequire(import.meta.url).resolve('hls.js/dist/hls.light.min.js') : new URL(`./web/${name}`, import.meta.url));
    cache.set(name, { data, type: WEB_FILES[name] });
  }
  return cache.get(name);
}

/** Only this PC's own files may run or load here (artwork search results come from TMDB). */
export const WEB_HEADERS = {
  'Content-Security-Policy': "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: https://image.tmdb.org; media-src 'self' blob:; connect-src 'self'; worker-src 'self' blob:; object-src 'none'; base-uri 'none'; frame-ancestors 'none'",
  'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer', 'Cache-Control': 'no-cache',
};
