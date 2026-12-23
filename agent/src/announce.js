// Announces the agent on the home network (mDNS `_signal._tcp`) so apps find it without typing an address.
// One announcer per network: a single one goes out wherever Windows prefers, which on a PC with Tailscale or a
// virtual machine is often not the Wi-Fi.
import os from 'node:os';
import { lanAddresses } from './util.js';
import { isTailscaleAddress } from './config.js';

const CHECK_MS = 60 * 1000;

export class Announcer {
  /**
   * @param {{name:string, port:number, txt:object, log:(s:string)=>void, addresses?:()=>string[], Bonjour?:any}} opts
   */
  constructor(opts) {
    this.opts = opts;
    this.on = new Map(); // address -> Bonjour
  }

  async start() {
    this.Bonjour = this.opts.Bonjour || (await import('bonjour-service')).Bonjour;
    if (this.stopped) return;
    this.refresh();
    // Wi-Fi may come up after the agent does, or hand out another address.
    this.timer = setInterval(() => this.refresh(), CHECK_MS);
    this.timer.unref?.();
  }

  refresh() {
    // Tailscale doesn't carry announcements.
    const want = (this.opts.addresses || lanAddresses)().filter((a) => !isTailscaleAddress(a));
    for (const [a, b] of this.on) if (!want.includes(a)) { this.on.delete(a); this.#close(b); }
    for (const a of want) {
      if (this.on.has(a)) continue;
      try { this.on.set(a, this.#announce(a)); this.opts.log(`[mdns] advertising _signal._tcp on ${a}`); } catch (e) { this.opts.log(`[mdns] ${a}: ${e.message}`); }
    }
  }

  #announce(address) {
    const { name, port, txt, log } = this.opts;
    const b = new this.Bonjour({ interface: address, bind: '0.0.0.0' }, (err) => log(`[mdns] ${address}: ${err?.message || err}`));
    const mdns = b.server?.mdns;
    if (mdns) {
      // Offer only the address that works on this network, not the PC's others.
      const here = (list) => list?.filter((r) => r.type !== 'A' || r.data === address);
      const respond = mdns.respond.bind(mdns);
      mdns.respond = (res, ...rest) => respond(Array.isArray(res) ? here(res) : { ...res, answers: here(res.answers), additionals: here(res.additionals) }, ...rest);
      mdns.on('error', (e) => log(`[mdns] ${address}: ${e.message}`));
    }
    // No probing: our own announcement on another network would look like a name clash.
    // Apple devices only look a host up here when its name ends in .local.
    b.publish({ name, type: 'signal', protocol: 'tcp', port, txt, probe: false, disableIPv6: true, host: `${os.hostname().split('.')[0]}.local` })
      .on('error', (e) => log(`[mdns] ${address}: ${e.message || e}`));
    return b;
  }

  async #close(b) {
    await new Promise((r) => { try { b.unpublishAll(() => r()); } catch { r(); } setTimeout(r, 1000).unref?.(); });
    try { b.destroy(); } catch { /* ignore */ }
  }

  async stop() {
    this.stopped = true;
    clearInterval(this.timer);
    const all = [...this.on.values()];
    this.on.clear();
    await Promise.all(all.map((b) => this.#close(b)));
  }
}
