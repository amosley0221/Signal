/* Signal in a browser. Talks to the agent that serves this page (docs/API.md). No build step, no framework. */
'use strict';
(() => {
  const $ = (id) => document.getElementById(id);
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);
  const store = { get: (k, d) => { try { return JSON.parse(localStorage.getItem(`signal.${k}`)) ?? d; } catch { return d; } }, set: (k, v) => { try { localStorage.setItem(`signal.${k}`, JSON.stringify(v)); } catch { /* private mode */ } } };
  const P = {
    home: 'M12 3 3 10.5V21h6v-6h6v6h6V10.5z', music: 'M12 3v10.6A4 4 0 1 0 14 17V7h5V3z', movie: 'M4 4h16v16H4zm2 2v2h2V6zm10 0v2h2V6zM6 16v2h2v-2zm10 0v2h2v-2zM6 11v2h2v-2zm10 0v2h2v-2zM10 6v5h4V6zm0 7v5h4v-5z', tv: 'M3 5h18v12h-6l2 3H7l2-3H3zm2 2v8h14V7z',
    search: 'M10 3a7 7 0 1 0 4.2 12.6l5.1 5.1 1.4-1.4-5.1-5.1A7 7 0 0 0 10 3zm0 2a5 5 0 1 1 0 10 5 5 0 0 1 0-10z', gear: 'M10.3 2h3.4l.5 2.7 1.8 1 2.6-.9 1.7 3-2.1 1.8v2.1l2.1 1.8-1.7 3-2.6-.9-1.8 1-.5 2.7h-3.4l-.5-2.7-1.8-1-2.6.9-1.7-3 2.1-1.8v-2.1L3.700 7.800l1.700-3 2.600.900 1.800-1zM12 9.200a3 3 0 1 0 0 6 3 3 0 0 0 0-6z',
    play: 'M7 4v16l13-8z', pause: 'M6 4h4v16H6zm8 0h4v16h-4z', next: 'M5 4v16l11-8zm12 0h3v16h-3z', prev: 'M19 4v16L8 12zM4 4h3v16H4z', shuffle: 'M16 4h5v5l-1.800-1.800-4.700 4.700-1.400-1.400 4.700-4.700zM3 5.400 4.400 4l5.400 5.400-1.400 1.400zM14.500 13.100l4.700 4.700L21 16v5h-5l1.800-1.800-4.700-4.700zM3 18.600 16 5.600 17.400 7l-13 13z',
    back: 'M20 11H7.800l5.600-5.600L12 4l-8 8 8 8 1.400-1.400L7.800 13H20z', down: 'M12 16 4 8l1.400-1.400L12 13.200l6.600-6.600L20 8z', check: 'M9 16.200 4.800 12l-1.400 1.400L9 19 21 7l-1.400-1.400z', list: 'M3 5h14v2H3zm0 5h14v2H3zm0 5h9v2H3zm12 0 6 3.500-6 3.500z', lyrics: 'M4 4h16v12H8l-4 4zm3 3v2h10V7zm0 4v2h7v-2z',
  };
  const icon = (n) => `<svg class="i" viewBox="0 0 24 24" aria-hidden="true"><path fill-rule="evenodd" d="${P[n]}"/></svg>`;
  const mins = (ms) => { const m = Math.round(ms / 60000); return m >= 60 ? `${Math.floor(m / 60)}h ${String(m % 60).padStart(2, '0')}m` : `${m} min`; };
  const clock = (s) => { s = Math.max(0, Math.floor(s || 0)); const h = Math.floor(s / 3600); const m = Math.floor(s / 60) % 60; return (h ? `${h}:${String(m).padStart(2, '0')}` : m) + ':' + String(s % 60).padStart(2, '0'); };
  const plural = (n, w) => `${n.toLocaleString()} ${w}${n === 1 ? '' : 's'}`;
  let toastT;
  const toast = (m) => { $('toast').textContent = m; $('toast').hidden = false; clearTimeout(toastT); toastT = setTimeout(() => { $('toast').hidden = true; }, 3500); };

  // ---- look ----
  const ACCENTS = { lime: ['#d4ff3a', '#08080a', '#d4ff3a', '#4a6600'], amber: ['#f2a93b', '#1a1300', '#f6b85a', '#8f5400'], orange: ['#ff6a3d', '#1a0800', '#ff8b66', '#b8390e'], pink: ['#ff5fa2', '#1a0010', '#ff8dbd', '#b81a5e'], violet: ['#a78bfa', '#12052e', '#bba6ff', '#6237d6'], blue: ['#5b7bff', '#ffffff', '#8ea2ff', '#2e4cd1'], mint: ['#3ddc97', '#00261a', '#6be8b0', '#0a7449'] };
  const sysLight = matchMedia('(prefers-color-scheme: light)');
  function look() {
    const theme = store.get('theme', 'system');
    const light = theme === 'light' || (theme === 'system' && sysLight.matches);
    const a = ACCENTS[store.get('accent', 'lime')] || ACCENTS.lime;
    const r = document.documentElement;
    r.toggleAttribute('data-light', light);
    r.style.setProperty('--acc', a[0]); r.style.setProperty('--on', a[1]); r.style.setProperty('--acct', light ? a[3] : a[2]);
  }
  sysLight.addEventListener('change', look);
  look();

  // ---- agent ----
  let token = store.get('token', null);
  let cat = null; let pc = 'your PC';
  async function api(path, opt = {}) {
    const r = await fetch(path, { ...opt, headers: { ...(token ? { Authorization: `Bearer ${token}` } : {}), ...(opt.body ? { 'Content-Type': 'application/json' } : {}) } });
    if (r.status === 401 && token) { token = null; store.set('token', null); pair(); throw new Error('unauthorized'); }
    if (!r.ok) throw Object.assign(new Error(`HTTP ${r.status}`), { status: r.status });
    return r;
  }
  const media = (path) => path + (path.includes('?') ? '&' : '?') + 'token=' + encodeURIComponent(token);
  const img = (url) => (url ? `<img loading="lazy" alt="" src="${esc(/^https?:/.test(url) ? url : media(url))}">` : '');
  // A picture that doesn't load gives way to the title behind it.
  document.addEventListener('error', (e) => { if (e.target.tagName === 'IMG') e.target.remove(); }, true);

  function deviceName() {
    const u = navigator.userAgent;
    const os = /iPhone/.test(u) ? 'iPhone' : /iPad/.test(u) ? 'iPad' : /Android/.test(u) ? 'Android' : /Windows/.test(u) ? 'Windows' : /Mac/.test(u) ? 'Mac' : /CrOS/.test(u) ? 'Chromebook' : /Linux/.test(u) ? 'Linux' : 'device';
    const b = /Edg\//.test(u) ? 'Edge' : /Firefox\//.test(u) ? 'Firefox' : /Chrome\//.test(u) ? 'Chrome' : /Safari\//.test(u) ? 'Safari' : 'Browser';
    return `${b} on ${os}`;
  }
  let pairing = 0;
  async function pair() {
    const me = ++pairing;
    document.body.classList.add('bare'); $('nav').hidden = true; $('bar').hidden = true;
    audio.pause();
    const show = (h) => { $('main').innerHTML = `<div class="center"><div>${h}</div></div>`; };
    show(`<h1>Signal</h1><p class="muted" style="margin:12px 0 24px">Your music, movies and shows from ${esc(pc)}, in this browser.</p><button class="pill acc" data-do="pair">Connect this browser</button>`);
    return me;
  }
  async function startPair() {
    const me = ++pairing;
    const show = (h) => { $('main').innerHTML = `<div class="center"><div>${h}</div></div>`; };
    const again = '<button class="pill acc" data-do="pair" style="margin-top:20px">Try again</button>';
    try {
      const { requestId, code } = await (await api('/api/pair/start', { method: 'POST', body: JSON.stringify({ deviceName: deviceName() }) })).json();
      show(`<p class="muted">Check for this code and tap Approve</p><div class="code">${esc(code)}</div><p>In the Signal Agent window on <b>${esc(pc)}</b>,<br>or in Signal on a phone that's already paired.</p>`);
      while (me === pairing) {
        await new Promise((r) => setTimeout(r, 1500));
        const s = await (await api(`/api/pair/status/${requestId}`)).json().catch(() => ({ status: 'pending' }));
        if (me !== pairing) return;
        if (s.status === 'approved' && s.token) { token = s.token; store.set('token', token); await load(); return; }
        if (s.status === 'denied') { show(`<h1>Not approved</h1>${again}`); return; }
        if (s.status === 'expired') { show(`<h1>That code ran out</h1>${again}`); return; }
      }
    } catch { show(`<h1>Can't reach ${esc(pc)}</h1>${again}`); }
  }

  // ---- library ----
  const byId = new Map(); // id → {kind, item, show}
  let albums = []; let artists = [];
  const albumKey = (t) => `${(t.albumArtist || t.artist || '').toLowerCase()}|${(t.album || '').toLowerCase()}`;
  const cover = (t) => (t && t.hasArt ? `/api/art/${t.id}?kind=cover&v=${t.mtime || 0}` : null);
  function index() {
    byId.clear();
    const al = new Map(); const ar = new Map();
    for (const t of cat.tracks) {
      byId.set(t.id, { kind: 'track', item: t });
      if (t.album) { const k = albumKey(t); if (!al.has(k)) al.set(k, { key: k, title: t.album, artist: t.albumArtist || t.artist, year: t.year, addedAt: 0, tracks: [] }); const a = al.get(k); a.tracks.push(t); a.addedAt = Math.max(a.addedAt, t.addedAt || 0); }
      if (t.artist) { const k = t.artist.toLowerCase(); if (!ar.has(k)) ar.set(k, { name: t.artist, tracks: [] }); ar.get(k).tracks.push(t); }
    }
    for (const a of al.values()) a.tracks.sort((x, y) => (x.disc || 1) - (y.disc || 1) || (x.track || 999) - (y.track || 999) || x.title.localeCompare(y.title));
    albums = [...al.values()].sort((a, b) => a.title.localeCompare(b.title));
    artists = [...ar.values()].sort((a, b) => a.name.localeCompare(b.name));
    // Several files of one movie are one poster: the copy you're watching, else the sharpest.
    const same = new Map();
    for (const m of cat.movies) {
      byId.set(m.id, { kind: 'movie', item: m });
      const k = `${m.title.normalize('NFD').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, '')}|${m.year || ''}`;
      if (!same.has(k)) same.set(k, []);
      same.get(k).push(m);
      m.copies = same.get(k);
    }
    for (const c of same.values()) c.sort((a, b) => (b.lastViewedAt || 0) - (a.lastViewedAt || 0) || (b.width || 0) - (a.width || 0) || (b.size || 0) - (a.size || 0));
    cat.movies = cat.movies.filter((m) => m.copies[0] === m);
    for (const v of cat.videos) byId.set(v.id, { kind: 'video', item: v });
    for (const s of cat.shows) { byId.set(s.id, { kind: 'show', item: s }); for (const e of episodes(s)) byId.set(e.id, { kind: 'episode', item: e, show: s }); }
  }
  /** In watch order, specials last. */
  const episodes = (s) => [...s.seasons].sort((a, b) => (a.number || 999) - (b.number || 999)).flatMap((x) => [...x.episodes].sort((a, b) => a.episode - b.episode));
  const started = (x) => !x.watched && x.viewOffsetMs >= 60000;
  function nextEpisode(s) {
    const eps = episodes(s);
    const going = eps.filter(started).sort((a, b) => (b.lastViewedAt || 0) - (a.lastViewedAt || 0))[0];
    if (going) return going;
    let last = -1;
    eps.forEach((e, i) => { if (e.watched && (last < 0 || (e.lastViewedAt || 0) >= (eps[last].lastViewedAt || 0))) last = i; });
    return eps.slice(last + 1).find((e) => !e.watched) || (last < 0 ? eps[0] : null);
  }
  function continuing() {
    const out = cat.movies.filter(started).map((m) => ({ at: m.lastViewedAt || 0, id: m.id, title: m.title, sub: `${mins(m.durationMs - m.viewOffsetMs)} left`, art: m.backdropUrl || m.posterUrl, x: m }));
    for (const s of cat.shows) {
      const eps = episodes(s);
      const at = Math.max(0, ...eps.map((e) => (e.watched || started(e) ? e.lastViewedAt || 0 : 0)));
      if (!at || Date.now() - at > 112 * 864e5) continue;
      const e = nextEpisode(s);
      if (e) out.push({ at, id: e.id, title: s.title, sub: `S${e.season} E${e.episode} · ${started(e) ? `${mins(e.durationMs - e.viewOffsetMs)} left` : e.title}`, art: e.thumbUrl || s.backdropUrl || s.posterUrl, x: e });
    }
    return out.sort((a, b) => b.at - a.at);
  }
  async function load() {
    try {
      cat = await (await api('/api/catalog')).json();
      index();
      document.body.classList.remove('bare'); $('nav').hidden = false;
      render(true);
    } catch (e) {
      if (e.message !== 'unauthorized') $('main').innerHTML = `<div class="center"><div><h1>Can't reach ${esc(pc)}</h1><p class="muted" style="margin:10px 0 20px">Check that the PC is on.</p><button class="pill acc" data-do="reload">Try again</button></div></div>`;
    }
  }

  // ---- pieces ----
  const pct = (x) => (started(x) && x.durationMs ? `<div class="prog"><i style="width:${Math.min(100, (100 * x.viewOffsetMs) / x.durationMs)}%"></i></div>` : '');
  const seen = (x) => (x.watched ? `<span class="ok" title="Watched">${icon('check')}</span>` : '');
  const poster = (x, href, sub) => `<a class="card" href="${href}"><div class="art">${esc(x.title)}${img(x.posterUrl)}${x.seasons ? '' : pct(x) + seen(x)}</div><b class="one">${esc(x.title)}</b><span class="muted small one" style="display:block">${esc(sub ?? x.year ?? '')}</span></a>`;
  const copyName = (m) => [m.width >= 3200 ? '4K' : m.width >= 1800 ? '1080p' : m.width >= 1200 ? '720p' : m.width ? 'SD' : null, m.container, m.size ? `${(m.size / 1e9).toFixed(1)} GB` : null].filter(Boolean).join(' · ') || 'Copy';
  const movieCard = (m) => poster(m, `#/movie/${m.id}`);
  const showCard = (s) => poster(s, `#/show/${s.id}`, plural(s.seasons.length, 'season'));
  const albumCard = (a) => `<a class="card" href="#/album/${encodeURIComponent(a.key)}"><div class="art sq">${esc(a.title)}${img(cover(a.tracks.find((t) => t.hasArt)))}</div><b class="one">${esc(a.title)}</b><span class="muted small one" style="display:block">${esc(a.artist || '')}</span></a>`;
  const watchCard = (w) => `<button class="card" data-watch="${esc(w.id)}"><div class="art wide">${esc(w.title)}${img(w.art)}${pct(w.x)}</div><b class="one">${esc(w.title)}</b><span class="muted small one" style="display:block">${esc(w.sub)}</span></button>`;
  const songRow = (t, i, num) => `<button class="song${now() && now().id === t.id ? ' on' : ''}" data-song="${i}" data-id="${esc(t.id)}">${num ? `<span class="n">${t.track || i + 1}</span>` : `<span class="art sq">${img(cover(t))}</span>`}<span class="grow"><b class="one">${esc(t.title)}</b><span class="muted small one" style="display:block">${esc([t.artist, num ? null : t.album].filter(Boolean).join(' · '))}</span></span><span class="muted small">${t.durationMs ? clock(t.durationMs / 1000) : ''}</span></button>`;
  const shelf = (title, cards, cls = '') => (cards.length ? `<h2>${title}</h2><div class="shelf ${cls}">${cards.join('')}</div>` : '');

  // Long lists are drawn a page at a time while scrolling.
  let lists = {}; let watcher = null;
  function lazy(name, items, draw, cls) { lists[name] = { items, draw, at: 0 }; return `<div class="${cls || ''}" data-list="${name}"></div>`; }
  function more(box) {
    const l = lists[box.dataset.list];
    const page = l.items.slice(l.at, l.at + 80);
    box.querySelector('.more')?.remove();
    box.insertAdjacentHTML('beforeend', page.map((x, i) => l.draw(x, l.at + i)).join(''));
    l.at += page.length;
    if (l.at < l.items.length) { box.insertAdjacentHTML('beforeend', '<div class="more" style="height:1px"></div>'); watcher.observe(box.querySelector('.more')); }
  }
  function drawLists() {
    watcher?.disconnect();
    watcher = new IntersectionObserver((es) => es.forEach((e) => { if (e.isIntersecting && e.target.isConnected) more(e.target.parentElement); }), { rootMargin: '1200px' });
    document.querySelectorAll('[data-list]').forEach(more);
  }

  // ---- pages ----
  let songsOnPage = [];
  const songs = (items, num) => { songsOnPage = items; return lazy('songs', items, (t, i) => songRow(t, i, num)); };
  const title = (t, extra = '') => `<div class="row"><h1 class="grow">${t}</h1>${extra}</div>`;
  const tabs = (base, all, on) => `<div class="tabs">${all.map(([k, l]) => `<a class="pill${k === on ? ' on' : ''}" href="#/${base}/${k}">${l}</a>`).join('')}</div>`;
  const byNew = (l) => [...l].sort((a, b) => (b.addedAt || 0) - (a.addedAt || 0));
  const showAdded = (s) => Math.max(0, ...episodes(s).map((e) => e.addedAt || 0));
  const sorted = (l) => [...l].sort((a, b) => a.title.replace(/^(the|a|an) /i, '').localeCompare(b.title.replace(/^(the|a|an) /i, '')));

  const pages = {
    home() {
      const cont = continuing();
      const week = Date.now() - 7 * 864e5;
      const n = (l) => l.filter((x) => (x.addedAt || 0) > week).length;
      const nt = n(cat.tracks); const nm = n(cat.movies); const ne = cat.shows.reduce((s, x) => s + n(episodes(x)), 0);
      const h = cont[0] || byNew(cat.movies).slice(0, 1).map((m) => ({ id: m.id, title: m.title, sub: mins(m.durationMs), art: m.backdropUrl || m.posterUrl, x: m, fresh: true }))[0];
      const hour = new Date().getHours();
      const t = now();
      return `<p class="muted">${new Date().toLocaleDateString([], { weekday: 'long' })} ${hour < 5 ? 'night' : hour < 12 ? 'morning' : hour < 18 ? 'afternoon' : 'evening'}</p><h1>What's on?</h1>
        <form class="search" data-search>${icon('search')}<input name="q" type="search" placeholder="Search songs, movies and shows" aria-label="Search"></form>
        <div class="tiles">${h ? `<button class="tile hero" data-watch="${esc(h.id)}">${img(h.art)}<div class="row" style="flex-wrap:nowrap"><div class="grow"><span class="tag" style="display:inline-block;margin-bottom:10px">${h.fresh ? 'New' : 'Continue'}</span><h1 class="one">${esc(h.title)}</h1><p class="one">${esc(h.sub)}</p>${pct(h.x)}</div><span class="round">${icon('play')}</span></div></button>` : ''}
        <button class="tile acc" data-do="${t ? 'now' : 'shuffleall'}"><span class="small">${t ? 'Playing' : 'Music'}</span><div style="min-width:0;width:100%"><h3 class="one" style="font-size:20px">${t ? esc(t.title) : 'Shuffle all'}</h3><p class="one" style="margin-bottom:10px">${t ? esc(t.artist || '') : plural(cat.tracks.length, 'song')}</p><span class="round dark" style="width:44px;height:44px">${icon(t ? 'music' : 'shuffle')}</span></div></button>
        <div class="tile"><span class="muted small">New this week</span><div><div class="big">${nt + nm + ne}</div><p class="muted small">${[nt && plural(nt, 'song'), nm && plural(nm, 'movie'), ne && plural(ne, 'episode')].filter(Boolean).join(' · ') || 'Nothing new'}</p></div></div></div>
        ${shelf('Continue watching', cont.slice(cont[0] === h ? 1 : 0, 20).map(watchCard), 'wide')}
        ${shelf('New movies', byNew(cat.movies).slice(0, 20).map(movieCard))}
        ${shelf('New episodes', [...cat.shows].sort((a, b) => showAdded(b) - showAdded(a)).slice(0, 20).map(showCard))}
        ${shelf('New music', byNew(albums).slice(0, 20).map(albumCard), 'sq')}`;
    },
    music(tab = 'albums') {
      const body = { albums: () => lazy('a', albums, albumCard, 'grid sq'), artists: () => lazy('r', artists, (a) => `<a class="song" href="#/artist/${encodeURIComponent(a.name)}"><span class="art sq" style="border-radius:50%">${img(cover(a.tracks.find((t) => t.hasArt)))}</span><span class="grow"><b class="one">${esc(a.name)}</b><span class="muted small">${plural(a.tracks.length, 'song')}</span></span></a>`), songs: () => songs([...cat.tracks].sort((a, b) => a.title.localeCompare(b.title))), new: () => lazy('a', byNew(albums), albumCard, 'grid sq'), videos: () => lazy('v', sorted(cat.videos), (v) => watchCard({ id: v.id, title: v.title, sub: v.artist || '', art: v.hasArt ? `/api/art/${v.id}?kind=thumb` : null, x: v }), 'grid sq') };
      const all = [['new', 'Recently added'], ['albums', 'Albums'], ['artists', 'Artists'], ['songs', 'Songs'], ...(cat.videos.length ? [['videos', 'Videos']] : [])];
      return title('Music', `<button class="pill acc" data-do="shuffleall">${icon('shuffle')}Shuffle all</button>`) + tabs('music', all, tab) + `<div style="margin-top:12px">${(body[tab] || body.albums)()}</div>`;
    },
    album(key) {
      const a = albums.find((x) => x.key === key);
      if (!a) return missing();
      return `${back()}<div class="head sq"><div class="art sq">${esc(a.title)}${img(cover(a.tracks.find((t) => t.hasArt)))}</div><div class="grow"><h1>${esc(a.title)}</h1><p class="muted" style="margin:8px 0 14px"><a href="#/artist/${encodeURIComponent(a.artist || '')}"><u>${esc(a.artist || '')}</u></a>${a.year ? ` · ${a.year}` : ''} · ${plural(a.tracks.length, 'song')} · ${mins(a.tracks.reduce((s, t) => s + (t.durationMs || 0), 0))}</p>${playBtns()}</div></div><div style="margin-top:22px">${songs(a.tracks, true)}</div>`;
    },
    artist(name) {
      const a = artists.find((x) => x.name.toLowerCase() === name.toLowerCase());
      const own = albums.filter((x) => (x.artist || '').toLowerCase() === name.toLowerCase());
      if (!a && !own.length) return missing();
      const list = a ? a.tracks : own.flatMap((x) => x.tracks);
      return `${back()}<h1 style="margin:18px 0 14px">${esc(a ? a.name : name)}</h1>${playBtns()}${shelf('Albums', own.map(albumCard), 'sq')}<h2>Songs</h2>${songs(list)}`;
    },
    movies(sort = 'az') { return title('Movies', `<span class="muted">${cat.movies.length}</span>`) + tabs('movies', [['az', 'A–Z'], ['new', 'Recently added'], ['unwatched', 'Unwatched']], sort) + (cat.movies.length ? lazy('m', sort === 'new' ? byNew(cat.movies) : sort === 'unwatched' ? sorted(cat.movies.filter((m) => !m.watched)) : sorted(cat.movies), movieCard, 'grid') : empty('movies')); },
    tv() { return title('TV Shows', `<span class="muted">${cat.shows.length}</span>`) + (cat.shows.length ? lazy('s', sorted(cat.shows), showCard, 'grid') : empty('shows')); },
    movie(id) {
      const m = byId.get(id)?.item;
      if (!m) return missing();
      return `${m.backdropUrl ? `<div class="backdrop">${img(m.backdropUrl)}</div>` : ''}${back()}<div class="head"><div class="art">${esc(m.title)}${img(m.posterUrl)}</div><div class="grow"><h1>${esc(m.title)}</h1>${facts(m, m.durationMs ? mins(m.durationMs) : null)}</div></div>
        <div class="row" style="margin:20px 0"><button class="pill acc" data-watch="${esc(id)}">${icon('play')}${started(m) ? `Resume · ${mins(m.durationMs - m.viewOffsetMs)} left` : 'Play'}</button>${started(m) ? `<button class="pill" data-watch="${esc(id)}" data-from="0">From the start</button>` : ''}<button class="pill" data-seen="${esc(id)}">${m.watched ? 'Mark unwatched' : 'Mark watched'}</button></div>${m.copies.length > 1 ? `<div class="tabs">${m.copies.map((c) => `<a class="pill${c === m ? ' on' : ''}" href="#/movie/${c.id}" data-replace>${esc(copyName(c))}</a>`).join('')}</div>` : ''}${about(m)}`;
    },
    show(id, season) {
      const s = byId.get(id)?.item;
      if (!s || !s.seasons) return missing();
      const nx = nextEpisode(s);
      const seas = [...s.seasons].sort((a, b) => (a.number || 999) - (b.number || 999));
      const on = seas.find((x) => String(x.number) === season) || seas.find((x) => nx && x.number === nx.season) || seas[0];
      const eps = [...(on?.episodes || [])].sort((a, b) => a.episode - b.episode);
      return `${s.backdropUrl ? `<div class="backdrop">${img(s.backdropUrl)}</div>` : ''}${back()}<div class="head"><div class="art">${esc(s.title)}${img(s.posterUrl)}</div><div class="grow"><h1>${esc(s.title)}</h1>${facts(s, plural(seas.length, 'season'))}</div></div>
        <div class="row" style="margin:20px 0">${nx ? `<button class="pill acc" data-watch="${esc(nx.id)}">${icon('play')}${started(nx) ? 'Resume' : 'Play'} S${nx.season} E${nx.episode}</button>` : ''}</div>${about(s)}
        <div class="tabs">${seas.map((x) => `<a class="pill${x === on ? ' on' : ''}" href="#/show/${id}/${x.number}" data-replace>${x.number ? `Season ${x.number}` : 'Specials'}</a>`).join('')}</div><p class="muted small" style="margin:8px 4px">${eps.filter((e) => e.watched).length} of ${eps.length} watched</p>
        ${eps.map((e) => `<button class="ep" data-watch="${esc(e.id)}"><div class="art wide">${esc(e.title)}${img(e.thumbUrl)}${pct(e)}${seen(e)}</div><div class="grow"><span class="muted small">E${e.episode}${e.durationMs ? ` · ${mins(e.durationMs)}` : ''}</span><h3 style="font-size:16px">${esc(e.title)}</h3><p class="muted small">${esc((e.summary || '').slice(0, 220))}</p></div></button>`).join('')}`;
    },
    search(q = '') {
      return `<form class="search" data-search>${icon('search')}<input id="q" name="q" type="search" value="${esc(q)}" placeholder="Search songs, movies and shows" aria-label="Search"></form><div id="found">${results(q)}</div>`;
    },
    settings() {
      const th = store.get('theme', 'system'); const ac = store.get('accent', 'lime');
      return `${title('Settings')}<h2>Theme</h2><div class="row">${[['system', 'Match device'], ['dark', 'Dark'], ['light', 'Light']].map(([k, l]) => `<button class="pill${th === k ? ' on' : ''}" data-theme="${k}">${l}</button>`).join('')}</div>
        <h2>Accent colour</h2><div class="row" style="gap:16px">${Object.entries(ACCENTS).map(([k, v]) => `<button class="sw${ac === k ? ' on' : ''}" data-accent="${k}" aria-label="${k}" style="background:${v[0]}"></button>`).join('')}</div>
        <h2>${esc(pc)}</h2><p class="muted" style="margin-bottom:14px">${plural(cat.tracks.length, 'song')} · ${plural(cat.movies.length, 'movie')} · ${plural(cat.shows.length, 'show')}</p><div class="row"><button class="pill" data-do="reload">Refresh library</button><button class="pill" data-do="signout">Disconnect this browser</button></div>`;
    },
  };
  const back = () => `<button class="pill" data-do="back">${icon('back')}Back</button>`;
  const missing = () => `${back()}<h2>That isn't in your library any more</h2>`;
  const empty = (w) => `<p class="muted" style="margin-top:30px">No ${w} yet. Add a folder in the Signal Agent window on ${esc(pc)}.</p>`;
  const playBtns = () => `<div class="row"><button class="pill acc" data-do="playpage">${icon('play')}Play</button><button class="pill" data-do="shufflepage">${icon('shuffle')}Shuffle</button></div>`;
  const facts = (x, len) => `<p class="row muted" style="margin-top:10px">${[x.year, len, (x.genres || []).slice(0, 3).join(', ')].filter(Boolean).map(esc).join(' · ')}${x.certificate ? `<span class="chip">${esc(x.certificate)}</span>` : ''}${x.rating ? `<span class="chip">★ ${Number(x.rating).toFixed(1)}</span>` : ''}</p>`;
  const about = (x) => `<p style="max-width:75ch">${esc(x.synopsis || '')}</p>${x.cast?.length ? `<p class="muted small" style="margin-top:10px;max-width:90ch">${x.director ? `Directed by ${esc(x.director)} · ` : ''}With ${x.cast.slice(0, 8).map(esc).join(', ')}</p>` : ''}`;
  const plain = (s) => String(s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '');
  function results(q) {
    const w = plain(q).split(/\s+/).filter(Boolean);
    songsOnPage = [];
    if (!w.length) return '<p class="muted">Type a title, artist, actor or genre.</p>';
    const hit = (...f) => { const s = plain(f.flat().join(' ')); return w.every((x) => s.includes(x)); };
    const m = cat.movies.filter((x) => hit(x.title, x.cast || [], x.director, x.genres || []));
    const s = cat.shows.filter((x) => hit(x.title, x.cast || [], x.genres || []));
    const e = cat.shows.flatMap((x) => episodes(x).filter((y) => hit(y.title)).map((y) => ({ id: y.id, title: y.title, sub: `${x.title} · S${y.season} E${y.episode}`, art: y.thumbUrl, x: y })));
    const a = albums.filter((x) => hit(x.title, x.artist));
    songsOnPage = cat.tracks.filter((x) => hit(x.title, x.artist, x.album)).slice(0, 60);
    return shelf('Movies', m.slice(0, 40).map(movieCard)) + shelf('Shows', s.slice(0, 40).map(showCard)) + shelf('Episodes', e.slice(0, 20).map(watchCard), 'wide') + shelf('Albums', a.slice(0, 30).map(albumCard), 'sq') + (songsOnPage.length ? `<h2>Songs</h2>${songsOnPage.map((t, i) => songRow(t, i)).join('')}` : '') || `<p class="muted">Nothing for “${esc(q)}”.</p>`;
  }

  const NAV = [['home', 'Home', 'home'], ['music', 'Music', 'music'], ['movies', 'Movies', 'movie'], ['tv', 'TV', 'tv'], ['', '', ''], ['search', 'Search', 'search'], ['settings', 'Settings', 'gear']];
  const scrolls = new Map(); let shown = null;
  function render(keep) {
    if (!cat) return;
    const hash = location.hash || '#/home';
    const [name, ...args] = hash.slice(2).split('/').map((x) => { try { return decodeURIComponent(x); } catch { return x; } });
    if (shown && !keep) scrolls.set(shown, scrollY);
    lists = {}; songsOnPage = [];
    $('main').innerHTML = (Object.hasOwn(pages, name) ? pages[name] : pages.home)(...args);
    const part = { album: 'music', artist: 'music', movie: 'movies', show: 'tv' }[name] || name;
    $('nav').innerHTML = NAV.map(([k, l, i]) => (k ? `<a href="#/${k}" class="${part === k ? 'on' : ''}"${part === k ? ' aria-current="page"' : ''}><span>${icon(i)}</span>${l}</a>` : '<span class="gap"></span>')).join('');
    drawLists();
    if (!keep) scrollTo(0, scrolls.get(hash) || 0);
    shown = hash;
    if (name === 'search' && !keep) $('q')?.focus();
  }
  addEventListener('hashchange', () => { if (!$('video').hidden) closeVideo(); $('now').hidden = true; render(); });

  // ---- music ----
  const audio = $('audio');
  let queue = []; let at = -1; let retry = null; let showQueue = false; let lyr = null; let lyrFor = null;
  function now() { return queue[at] || null; }
  function play(list, i, shuffle) {
    if (!list.length) return;
    queue = [...list]; at = i;
    if (shuffle) { for (let k = queue.length - 1; k > 0; k--) { const j = Math.floor(Math.random() * (k + 1)); [queue[k], queue[j]] = [queue[j], queue[k]]; } at = 0; }
    start();
  }
  function start() {
    const t = now();
    if (!t) return;
    if (retry) URL.revokeObjectURL(retry);
    retry = null;
    audio.src = media(`/api/stream/${t.id}`);
    audio.play().catch(() => {});
    document.title = `${t.title} · Signal`;
    if ('mediaSession' in navigator) navigator.mediaSession.metadata = new MediaMetadata({ title: t.title, artist: t.artist || '', album: t.album || '', artwork: t.hasArt ? [{ src: media(cover(t)) }] : [] });
    drawBar(); drawNow();
    document.querySelectorAll('.song[data-id]').forEach((b) => b.classList.toggle('on', b.dataset.id === t.id));
  }
  const step = (d) => { if (d < 0 && audio.currentTime > 4) { audio.currentTime = 0; return; } if (queue[at + d]) { at += d; start(); } else if (d > 0) audio.pause(); };
  const toggle = () => { if (audio.paused) audio.play().catch(() => {}); else audio.pause(); };
  audio.addEventListener('ended', () => step(1));
  // Formats this browser can't play (ALAC, AIFF): the PC makes a FLAC copy instead.
  audio.addEventListener('error', async () => {
    const t = now();
    if (!t || !audio.getAttribute('src')) return;
    if (retry) { toast(`This browser can't play ${t.title}`); return; }
    try {
      retry = 'loading';
      const b = await (await api(`/api/download/${t.id}?quality=16-44`)).blob();
      if (now() !== t) return;
      retry = URL.createObjectURL(b); audio.src = retry; audio.play().catch(() => {});
    } catch { if (now() === t) toast(`Couldn't load ${t.title}`); }
  });
  function drawBar() {
    const t = now();
    $('bar').hidden = !t || !token;
    if (!t) return;
    $('bar').innerHTML = `<button class="row grow" style="flex-wrap:nowrap" data-do="now" aria-label="Open Now Playing"><span class="art sq">${img(cover(t))}</span><span class="grow"><b class="one">${esc(t.title)}</b><span class="small one" style="display:block">${esc(t.artist || '')}</span></span></button>
      <button class="round sm" data-do="prev" aria-label="Previous">${icon('prev')}</button><button class="round sm" data-do="toggle" aria-label="Play or pause">${icon(audio.paused ? 'play' : 'pause')}</button><button class="round sm" data-do="next" aria-label="Next">${icon('next')}</button><div class="prog"><i id="barp"></i></div>`;
    tick();
  }
  async function drawNow() {
    const t = now(); const el = $('now');
    if (!t || el.hidden) return;
    if (lyrFor !== t.id) {
      lyrFor = t.id; lyr = null;
      api(`/api/lyrics/${t.id}`).then((r) => r.json()).then((l) => { if (lyrFor === t.id) { lyr = l.lines?.length ? l : null; if (lyr) drawNow(); } }).catch(() => {});
      tint(t);
    }
    const tr = new Map((lyr?.translation || []).map((l) => [l.t, l.text]));
    el.innerHTML = `<div class="row" style="flex-wrap:nowrap"><button class="round" style="background:rgba(255,255,255,.14);color:#fff;width:44px;height:44px" data-do="closenow" aria-label="Close">${icon('down')}</button><div class="grow"><h3 class="one" style="font-size:19px">${esc(t.title)}</h3><p class="muted one">${esc([t.artist, t.album].filter(Boolean).join(' · '))}</p></div></div>
      ${showQueue ? `<div class="mid solo"><div class="queue">${queue.slice(at, at + 200).map((x, i) => `<button class="song${i ? '' : ' on'}" data-jump="${at + i}"><span class="grow"><b class="one">${esc(x.title)}</b><span class="muted small">${esc(x.artist || '')}</span></span></button>`).join('')}</div></div>`
        : `<div class="mid ${lyr ? 'has-lyr' : 'solo'}"><div class="art sq cover">${esc(t.album || t.title)}${img(cover(t))}</div>${lyr ? `<div class="lyr">${lyr.lines.map((l) => `<button data-t="${l.t}">${esc(l.text) || '♪'}${tr.get(l.t) ? `<small>${esc(tr.get(l.t))}</small>` : ''}</button>`).join('')}</div>` : ''}</div>`}
      <div class="glass"><input type="range" id="seek" min="0" max="1000" value="0" aria-label="Position"><div class="row small muted" style="justify-content:space-between"><span id="t0"></span><span>${esc([t.container, t.bitDepth && t.sampleRate ? `${t.bitDepth}-bit / ${t.sampleRate / 1000} kHz` : null].filter(Boolean).join(' · '))}</span><span id="t1"></span></div>
      <div class="row" style="flex-wrap:nowrap;justify-content:center;margin-top:6px"><button class="round sm" data-do="queue" aria-label="${showQueue ? 'Lyrics' : 'Up next'}">${icon(showQueue ? 'lyrics' : 'list')}</button><span class="grow"></span><button class="round sm" data-do="prev" aria-label="Previous">${icon('prev')}</button><button class="round" data-do="toggle" aria-label="Play or pause">${icon(audio.paused ? 'play' : 'pause')}</button><button class="round sm" data-do="next" aria-label="Next">${icon('next')}</button><span class="grow"></span><input class="vol" type="range" id="vol" min="0" max="100" value="${Math.round(audio.volume * 100)}" aria-label="Volume" style="width:110px"></div></div>`;
    tick(true);
  }
  function tint(t) {
    const el = $('now'); el.style.setProperty('--h', [...albumKey(t)].reduce((h, c) => (h * 31 + c.charCodeAt(0)) % 360, 7)); el.style.setProperty('--s', '30%');
    if (!t.hasArt) return;
    const im = new Image();
    im.onload = () => {
      try {
        const c = document.createElement('canvas'); c.width = c.height = 24;
        const g = c.getContext('2d'); g.drawImage(im, 0, 0, 24, 24);
        const d = g.getImageData(0, 0, 24, 24).data; const bins = new Float64Array(24); let sat = 0;
        for (let i = 0; i < d.length; i += 4) {
          const [r, gr, b] = [d[i] / 255, d[i + 1] / 255, d[i + 2] / 255]; const mx = Math.max(r, gr, b); const df = mx - Math.min(r, gr, b);
          if (df < 0.06 || mx < 0.12) continue;
          const h = 60 * (mx === r ? ((gr - b) / df + 6) % 6 : mx === gr ? (b - r) / df + 2 : (r - gr) / df + 4);
          bins[Math.min(23, Math.floor(h / 15))] += df; sat += df / mx;
        }
        const best = bins.indexOf(Math.max(...bins));
        if (lyrFor === t.id) { el.style.setProperty('--h', best * 15 + 7); el.style.setProperty('--s', `${Math.min(60, Math.round((sat / 576) * 110))}%`); }
      } catch { /* keep the fallback */ }
    };
    im.src = media(cover(t));
  }
  let lineOn = -1; let dragging = false;
  function tick(force) {
    const t = now(); if (!t) return;
    const dur = Number.isFinite(audio.duration) && audio.duration > 0 ? audio.duration : (t.durationMs || 0) / 1000; const p = audio.currentTime;
    if ($('barp')) $('barp').style.width = `${dur ? (100 * p) / dur : 0}%`;
    if ($('now').hidden || !$('seek')) return;
    if (!dragging) $('seek').value = dur ? (1000 * p) / dur : 0;
    $('t0').textContent = clock(p); $('t1').textContent = `-${clock(dur - p)}`;
    if (!lyr || showQueue || lyr.synced === false) return;
    let i = -1; lyr.lines.forEach((l, k) => { if (l.t <= p + 0.2) i = k; });
    if (i === lineOn && !force) return;
    lineOn = i;
    const box = document.querySelector('.lyr'); if (!box) return;
    [...box.children].forEach((b, k) => b.classList.toggle('on', k === i));
    const b = box.children[Math.max(0, i)]; if (b) box.scrollTo({ top: b.offsetTop - box.offsetTop - box.clientHeight / 2 + b.clientHeight / 2, behavior: force ? 'auto' : 'smooth' });
  }
  audio.addEventListener('timeupdate', () => tick());
  for (const e of ['play', 'pause']) audio.addEventListener(e, () => document.querySelectorAll('[data-do=toggle]').forEach((b) => { b.innerHTML = icon(audio.paused ? 'play' : 'pause'); }));
  if ('mediaSession' in navigator) for (const [k, f] of [['play', toggle], ['pause', toggle], ['previoustrack', () => step(-1)], ['nexttrack', () => step(1)]]) { try { navigator.mediaSession.setActionHandler(k, f); } catch { /* not supported */ } }

  // ---- video ----
  let vid = null; // {id, hls, info, q, a, el, ...}
  async function watch(id, from) {
    const e = byId.get(id);
    if (!e) return;
    audio.pause();
    closeVideo(true);
    const x = e.item;
    const eps = e.show ? episodes(e.show) : [];
    const nx = e.show ? eps[eps.indexOf(x) + 1] : null;
    const v = vid = { id, x, next: nx, subs: [...(x.subtitles || [])], a: 0, sent: 0 };
    const box = $('video'); box.hidden = false; box.className = '';
    document.body.style.overflow = 'hidden';
    box.innerHTML = `<div class="vtop"><button class="round sm" data-do="closevideo" aria-label="Back">${icon('back')}</button><div class="grow"><h3 class="one">${esc(e.show ? e.show.title : x.title)}</h3><p class="small one" style="opacity:.8">${esc(e.show ? `S${x.season} E${x.episode} · ${x.title}` : x.year || x.artist || '')}</p></div><span id="vopt" class="row"></span></div><div class="vmsg" id="vmsg">Loading from ${esc(pc)}…</div><video controls playsinline autoplay></video>`;
    v.el = box.querySelector('video');
    const start = from != null ? from : x.watched ? 0 : (x.viewOffsetMs || 0) / 1000;
    v.el.addEventListener('playing', () => { $('vmsg').textContent = ''; wakeUi(); });
    v.el.addEventListener('waiting', () => { if (vid === v && !v.el.currentTime) $('vmsg').textContent = `Loading from ${pc}…`; });
    v.el.addEventListener('timeupdate', () => { if (Date.now() - v.sent > 15000 && !v.el.paused) report(v); });
    v.el.addEventListener('pause', () => report(v));
    v.el.addEventListener('ended', () => { report(v, true); if (vid === v && v.next) watch(v.next.id); else if (vid === v) closeVideo(); });
    v.el.addEventListener('error', () => { if (vid !== v || v.hls) return; if (!v.q && v.info?.canConvert) { source(v, v.info.qualities[0].id, v.el.currentTime || start); } else $('vmsg').textContent = "This browser can't play this video"; });
    v.info = await api(`/api/play/${id}`).then((r) => r.json()).catch(() => ({ canConvert: false }));
    if (vid !== v) return;
    v.subs.push(...(v.info.subtitles || []));
    v.a = Math.max(0, (v.info.audio || []).findIndex((a) => a.default));
    const pref = store.get('quality', 'auto');
    const q = !v.info.canConvert ? null : pref !== 'auto' && pref !== 'original' ? (v.info.qualities.find((y) => Number(y.id) <= Number(pref)) || v.info.qualities.at(-1)).id : v.info.webSafe ? null : v.info.qualities[0].id;
    source(v, q, start);
  }
  function source(v, q, t) {
    v.q = q; v.hls?.destroy(); v.hls = null;
    const seek = () => { if (t > 0) v.el.currentTime = t; };
    if (!q) { v.el.src = media(`/api/stream/${v.id}`); v.el.addEventListener('loadedmetadata', seek, { once: true }); } else {
      const url = media(`/api/hls/${v.id}/index.m3u8?q=${q}&a=${v.a}&start=${Math.floor(t || 0)}`);
      if (window.Hls?.isSupported()) {
        // The PC needs a few seconds to begin converting: be patient with the first pieces.
        const tries = { maxNumRetry: 4, retryDelayMs: 1000, maxRetryDelayMs: 8000 };
        v.el.removeAttribute('src');
        v.hls = new Hls({ startPosition: t || 0, maxBufferLength: 30, maxMaxBufferLength: 40, backBufferLength: 60, fragLoadPolicy: { default: { maxTimeToFirstByteMs: 50000, maxLoadTimeMs: 120000, timeoutRetry: tries, errorRetry: tries } } });
        v.hls.on(Hls.Events.ERROR, (_, d) => { if (!d.fatal || vid !== v) return; if (d.type === Hls.ErrorTypes.MEDIA_ERROR && !v.recovered) { v.recovered = true; v.hls.recoverMediaError(); } else $('vmsg').textContent = `${pc} couldn't convert this video`; });
        v.hls.loadSource(url); v.hls.attachMedia(v.el);
      } else { v.el.src = url; v.el.addEventListener('loadedmetadata', seek, { once: true }); }
    }
    v.el.play().catch(() => {});
    options(v);
  }
  function options(v) {
    const sel = (name, label, list, on) => (list.length > 1 ? `<select data-v="${name}" aria-label="${label}">${list.map(([k, l]) => `<option value="${esc(k)}"${String(k) === String(on) ? ' selected' : ''}>${esc(l)}</option>`).join('')}</select>` : '');
    $('vopt').innerHTML = sel('q', 'Quality', [['', 'Original'], ...(v.info.canConvert ? v.info.qualities.map((q) => [q.id, q.label]) : [])], v.q || '')
      // The file as it is plays its own first sound; other tracks come from a converted version.
      + (v.info.canConvert ? sel('a', 'Sound', (v.info.audio || []).map((a) => [a.index, a.label]), v.a) : '')
      + sel('s', 'Subtitles', [['', 'Subtitles off'], ...v.subs.map((s, i) => [i, s.label])], v.sub ?? '')
      + (v.next ? `<button class="pill" style="min-height:40px;background:rgba(40,40,46,.92)" data-watch="${esc(v.next.id)}">Next${icon('next')}</button>` : '');
  }
  async function subtitle(v, i) {
    v.el.querySelectorAll('track').forEach((t) => { t.track.mode = 'disabled'; t.remove(); });
    v.sub = i;
    if (i === '') return;
    const s = v.subs[i];
    if (/\/e\d+$/.test(s.url)) toast('Getting the subtitles out of the video. For a big file this can take a few minutes.');
    try {
      let txt = await (await api(s.url)).text();
      if (vid !== v || v.sub !== i) return;
      if (!/^\uFEFF?WEBVTT/.test(txt)) txt = `WEBVTT\n\n${txt.replace(/\r/g, '').replace(/(\d\d:\d\d:\d\d),(\d{3})/g, '$1.$2')}`;
      const t = document.createElement('track'); t.kind = 'subtitles'; t.label = s.label; t.srclang = (s.language || 'en').slice(0, 2); t.src = URL.createObjectURL(new Blob([txt], { type: 'text/vtt' })); t.default = true;
      v.el.append(t); t.track.mode = 'showing';
    } catch { toast("Couldn't load those subtitles"); }
  }
  function report(v, done) {
    const p = Math.round(v.el.currentTime * 1000); const d = v.x.durationMs || Math.round((v.el.duration || 0) * 1000);
    if (!done && p < 5000) return;
    v.sent = Date.now();
    saveProgress(v.x, done ? d : p, done || (d > 0 && p >= d * 0.92));
  }
  function saveProgress(x, positionMs, watched) {
    // The PC does the same for copies of the same length (docs/API.md).
    for (const c of [x, ...(x.copies || []).filter((c) => c !== x && Math.abs((c.durationMs || 0) - x.durationMs) <= x.durationMs * 0.02)]) { c.viewOffsetMs = watched ? 0 : positionMs; c.watched = watched; c.lastViewedAt = Date.now(); }
    if (byId.get(x.id)?.kind === 'video') return;
    api('/api/progress', { method: 'POST', body: JSON.stringify({ id: x.id, positionMs, watched }), keepalive: true }).catch(() => {});
  }
  function closeVideo(quiet) {
    if (!vid) return;
    const v = vid; vid = null;
    if (v.el.currentTime) report(v, v.el.ended);
    v.hls?.destroy(); v.el.pause(); v.el.removeAttribute('src'); v.el.load();
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    $('video').hidden = true; $('video').innerHTML = ''; document.body.style.overflow = '';
    if (!quiet) render(true);
  }
  let uiT;
  function wakeUi() { const b = $('video'); b.classList.remove('idle'); clearTimeout(uiT); uiT = setTimeout(() => { if (vid && !vid.el.paused && document.activeElement?.tagName !== 'SELECT') b.classList.add('idle'); }, 3000); }
  for (const e of ['pointermove', 'pointerdown', 'keydown']) $('video').addEventListener(e, wakeUi);
  addEventListener('pagehide', () => { if (vid?.el.currentTime) report(vid); });

  // ---- input ----
  const actions = {
    pair: startPair, reload: load, back: () => (history.length > 1 ? history.back() : (location.hash = '#/home')), toggle, next: () => step(1), prev: () => step(-1),
    now() { $('now').hidden = false; lineOn = -1; drawNow(); }, closenow() { $('now').hidden = true; }, queue() { showQueue = !showQueue; drawNow(); }, closevideo: () => closeVideo(),
    shuffleall: () => { play(cat.tracks, 0, true); render(true); }, playpage: () => play(songsOnPage, 0), shufflepage: () => play(songsOnPage, 0, true),
    signout() { audio.pause(); audio.removeAttribute('src'); queue = []; at = -1; token = null; cat = null; store.set('token', null); pair(); },
  };
  document.addEventListener('click', (e) => {
    const b = e.target.closest('[data-do],[data-watch],[data-song],[data-jump],[data-t],[data-theme],[data-accent],[data-seen],[data-replace]');
    if (!b) return;
    const d = b.dataset;
    if (d.do) actions[d.do]?.();
    else if (d.watch) watch(d.watch, d.from != null ? Number(d.from) : null);
    else if (d.song != null) play(songsOnPage, Number(d.song));
    else if (d.jump) { at = Number(d.jump); start(); } else if (d.t) { audio.currentTime = Number(d.t); if (audio.paused) toggle(); } else if (d.theme) { store.set('theme', d.theme); look(); render(true); } else if (d.accent) { store.set('accent', d.accent); look(); render(true); } else if (d.seen) { const x = byId.get(d.seen).item; saveProgress(x, x.watched ? 0 : x.durationMs, !x.watched); render(true); } else if ('replace' in d) { e.preventDefault(); history.replaceState(null, '', b.getAttribute('href')); render(true); }
  });
  document.addEventListener('submit', (e) => { if (!e.target.matches('[data-search]')) return; e.preventDefault(); const q = new FormData(e.target).get('q'); if ($('q')) $('q').blur(); else location.hash = `#/search/${encodeURIComponent(q)}`; });
  document.addEventListener('input', (e) => {
    const t = e.target;
    if (t.id === 'q') { history.replaceState(null, '', `#/search/${encodeURIComponent(t.value)}`); shown = location.hash; $('found').innerHTML = results(t.value); } else if (t.id === 'seek') dragging = true; else if (t.id === 'vol') audio.volume = t.value / 100;
  });
  document.addEventListener('change', (e) => {
    const t = e.target;
    if (t.id === 'seek') { dragging = false; const d = Number.isFinite(audio.duration) ? audio.duration : 0; if (d) audio.currentTime = (d * t.value) / 1000; } else if (t.dataset.v && vid) {
      const v = vid; const p = v.el.currentTime;
      if (t.dataset.v === 'q') { store.set('quality', t.value || 'original'); source(v, t.value || null, p); } else if (t.dataset.v === 'a') { v.a = Number(t.value); source(v, v.q || v.info.qualities[0].id, p); } else subtitle(v, t.value === '' ? '' : Number(t.value));
      t.blur();
    }
  });
  document.addEventListener('keydown', (e) => {
    if (e.target.matches('input,select,textarea') || e.ctrlKey || e.metaKey || e.altKey) return;
    if (vid) {
      const v = vid.el;
      if (e.key === 'Escape') closeVideo(); else if (e.key === 'f') { if (document.fullscreenElement) document.exitFullscreen(); else $('video').requestFullscreen?.(); } else if (e.target === v) return; else if (e.key === ' ') { e.preventDefault(); if (v.paused) v.play(); else v.pause(); } else if (e.key === 'ArrowLeft') v.currentTime -= 10; else if (e.key === 'ArrowRight') v.currentTime += 10;
    } else if (e.key === 'Escape') $('now').hidden = true; else if (e.key === ' ' && now() && !e.target.closest('button,a')) { e.preventDefault(); toggle(); } else if (e.key === '/' && cat) { e.preventDefault(); location.hash = '#/search'; }
  });

  fetch('/api/info').then((r) => r.json()).then((i) => { pc = i.name || pc; }).catch(() => {}).finally(() => (token ? load() : pair()));
})();
