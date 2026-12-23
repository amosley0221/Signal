import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { Agent } from '../src/agent.js';
import { normalizeConfig } from '../src/config.js';

test('copies of a movie share one place; a longer cut keeps its own', async () => {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'signal-copies-'));
  const files = { 'Low Orbit (2025) 4K.mp4': 6000, 'Low Orbit (2025) 1080p.mp4': 6010, 'Low Orbit (2025) Extended.mp4': 7200, 'Low Orbit (1999).mp4': 6000 };
  fs.mkdirSync(path.join(tmp, 'Movies'));
  for (const [f, s] of Object.entries(files)) fs.writeFileSync(path.join(tmp, 'Movies', f), String(s));
  const agent = new Agent(normalizeConfig({ name: 'T', port: 0, dataDir: path.join(tmp, 'data'), libraries: [{ id: 'm', name: 'Movies', type: 'movies', path: path.join(tmp, 'Movies') }] }, tmp), { mdns: false, watch: false, periodic: false, logFile: false, quiet: true });
  try {
    await agent.start({ port: 0, host: '127.0.0.1' });
    await agent.initialScan;
    // Not real videos, so give them their lengths here.
    for (const m of agent.catalog.getCatalog().movies) agent.catalog.get(m.id).entry.meta.durationMs = Number(fs.readFileSync(agent.catalog.get(m.id).abs, 'utf8')) * 1000;
    agent.catalog.markDirty();
    const movies = () => agent.catalog.getCatalog().movies.map((m) => [m.title, m.year, m.durationMs, m.viewOffsetMs]).sort((a, b) => a[1] - b[1] || a[2] - b[2]);
    assert.deepEqual(movies().map((m) => m.slice(0, 3)), [['Low Orbit', 1999, 6e6], ['Low Orbit', 2025, 6e6], ['Low Orbit', 2025, 6.01e6], ['Low Orbit', 2025, 7.2e6]]);
    await agent.catalog.progress({ id: agent.catalog.getCatalog().movies.find((m) => m.year === 2025 && m.durationMs === 6e6).id, positionMs: 123000, watched: false });
    assert.deepEqual(movies().map((m) => m[3]), [0, 123000, 123000, 0]);
  } finally {
    await agent.stop();
    fs.rmSync(tmp, { recursive: true, force: true });
  }
});
