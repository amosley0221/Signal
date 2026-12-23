import { test } from 'node:test';
import assert from 'node:assert/strict';
import { Announcer } from '../src/announce.js';

class FakeBonjour {
  static all = [];
  constructor(opts) {
    this.opts = opts; this.sent = []; FakeBonjour.all.push(this);
    this.server = { mdns: { respond: (r) => this.sent.push(r), on() {} } };
  }
  publish(s) { this.service = s; return { on() {} }; }
  unpublishAll(cb) { cb(); }
  destroy() { this.closed = true; }
}

test('announces on every home network with that network\'s own address, and follows changes', async () => {
  let addresses = ['100.106.236.105', '192.168.68.85', '192.168.56.1'];
  const a = new Announcer({ name: 'PC', port: 8765, txt: {}, log() {}, addresses: () => addresses, Bonjour: FakeBonjour });
  await a.start();
  const [wifi, vm] = FakeBonjour.all;
  assert.deepEqual(FakeBonjour.all.map((b) => b.opts.interface), ['192.168.68.85', '192.168.56.1']); // not Tailscale
  assert.match(wifi.service.host, /\.local$/);
  assert.equal(wifi.service.probe, false);
  const records = ['100.106.236.105', '192.168.68.85', '192.168.56.1'].map((data) => ({ type: 'A', data }));
  wifi.server.mdns.respond([{ type: 'PTR' }, ...records]);
  wifi.server.mdns.respond({ answers: [{ type: 'PTR' }], additionals: records });
  assert.deepEqual(wifi.sent[0], [{ type: 'PTR' }, records[1]]);
  assert.deepEqual(wifi.sent[1], { answers: [{ type: 'PTR' }], additionals: [records[1]] });

  addresses = ['192.168.68.90', '192.168.56.1'];
  a.refresh();
  await new Promise((r) => setTimeout(r, 10));
  assert.equal(wifi.closed, true);
  assert.equal(vm.closed, undefined);
  assert.deepEqual([...a.on.keys()].sort(), ['192.168.56.1', '192.168.68.90']);
  await a.stop();
  assert.ok(FakeBonjour.all.every((b) => b.closed));
});
