# Signal Agent HTTP API (v1)

The Signal Agent runs on the PC (e.g. STUDIO-PC) and serves the media folders to the
Signal Player Android app. Plain HTTP on the LAN (or over Tailscale). Default port **8765**.

## Discovery
- mDNS / DNS-SD service type `_signal._tcp`, port = agent port, announced on each home network with that network's address.
  TXT records: `name=<pc name>`, `version=<agent version>`, `id=<stable agent id>`, `plex=1|0`.
- The app also accepts a manually typed `host[:port]`.

## Auth
Every endpoint except `GET /api/info`, `POST /api/pair/start` and `GET /api/pair/status/:id`
requires the device token, sent either as header `Authorization: Bearer <token>`
or as query parameter `?token=<token>` (used by Cast / Sonos receivers that cannot send headers).
Unauthorized → `401 {"error":"unauthorized"}`.

## Web app (agent 1.0.75+)
`GET /app` serves the browser version of Signal (files in `agent/src/web`). It pairs like a phone and uses the same endpoints. `GET /` from
another device redirects there; on the PC itself `/` is the setup page. The files are public, the library is not.

## Endpoints

### `GET /api/info`
`{"name":"STUDIO-PC","version":"1.0.0","id":"<uuid>","plex":true,"addresses":["192.168.1.20"]}`

### Pairing
- `POST /api/pair/start` body `{"deviceName":"Galaxy Z Fold6"}` →
  `{"requestId":"<id>","code":"482913"}`. The agent shows the same code on the PC
  (console + admin page `http://localhost:<port>/`) and waits for approval there.
- `GET /api/pair/status/:requestId` → `{"status":"pending"|"approved"|"denied"|"expired","token":"<token, only when approved>"}`.
  Requests expire after 5 minutes.

### `GET /api/libraries`
```json
[{"id":"l1","name":"Suno Music","type":"music","path":"D:\\Music\\Suno","count":146,"bytes":10522669875}]
```
`type` ∈ `music | musicvideos | movies | tv`.

### `GET /api/catalog`
Full catalogue. All durations are milliseconds, all times are epoch ms. Optional fields may be omitted or null.
```json
{
  "generatedAt": 1790000000000,
  "tracks": [{
    "id":"a1b2", "libraryId":"l1", "title":"Chrome Hearts Don't Break", "artist":"Velvet Static",
    "album":"Neon Cathedral", "albumArtist":"Velvet Static", "year":2026, "disc":1, "track":1,
    "durationMs":228000, "container":"WAV", "codec":"PCM", "bitDepth":24, "sampleRate":96000,
    "size":131000000, "mtime":1790000000000, "addedAt":1790000000000,
    "genres":["synthwave","night drive"], "hasArt":true, "hasLyrics":true, "hasTranslation":false,
    "lyricsLang":"en", "relPath":"Neon Cathedral/01 Chrome Hearts.wav"
  }],
  "videos": [{
    "id":"v1", "libraryId":"l2", "title":"Chrome Hearts (Official Video)", "artist":"Velvet Static",
    "album":"Neon Cathedral", "durationMs":228000, "width":3840, "height":2160, "hdr":true,
    "container":"MP4", "size":900000000, "addedAt":1790000000000, "hasArt":false
  }],
  "movies": [{
    "id":"m1", "libraryId":"l4", "title":"Low Orbit", "year":2025, "durationMs":7440000,
    "genres":["Sci-fi"], "director":"A. Director", "synopsis":"…", "cast":["Actor One","Actor Two"],
    "rating":7.9, "certificate":"PG-13", "posterUrl":"/api/art/m1?kind=poster",
    "backdropUrl":"/api/art/m1?kind=backdrop", "matchedBy":"PLEX · TMDB",
    "viewOffsetMs":2500000, "watched":false, "lastViewedAt":1790000000000, "width":1920, "height":1080, "container":"MKV",
    "size":4000000000, "addedAt":1790000000000,
    "subtitles":[{"id":"s0","language":"en","label":"English","format":"srt","url":"/api/subtitle/m1/s0"}],
    "chapters":[{"title":"Opening","startMs":0}]
  }],
  "shows": [{
    "id":"sh1", "libraryId":"l3", "title":"The Ballast", "year":2024, "genres":["Sci-fi"],
    "synopsis":"…", "cast":["…"], "rating":8.1, "certificate":"TV-14",
    "posterUrl":"/api/art/sh1?kind=poster", "backdropUrl":"/api/art/sh1?kind=backdrop",
    "matchedBy":"PLEX · TVDB",
    "seasons":[{"number":1,"episodes":[{
      "id":"e1", "season":1, "episode":1, "title":"Pilot", "summary":"…", "durationMs":2880000,
      "viewOffsetMs":0, "watched":false, "lastViewedAt":null, "addedAt":1790000000000, "size":1200000000, "container":"MKV",
      "width":1920, "height":1080, "thumbUrl":"/api/art/e1?kind=thumb", "subtitles":[], "chapters":[]
    }]}]
  }]
}
```
`continueWatching` (optional, only when the PC has Plex): ids of movies and episodes in Plex's own Continue Watching row,
in Plex's order. The agent re-reads it every 5 minutes and shortly after a progress report. The app uses it for PC items and
applies a 16-week cut-off to phone-only items.

URLs in the catalogue are relative to the agent base URL; the app appends the token.

### Media
- `GET /api/stream/:id` — raw file with HTTP Range support (`206 Partial Content`), correct `Content-Type`.
- `GET /api/download/:id?quality=original|16-44|apple` — full file with `Content-Disposition`; Range supported (resumable).
  `16-44` transcodes lossless audio to 16-bit/44.1 kHz FLAC when `ffmpeg` is on the PATH, otherwise serves the original
  and sets header `X-Signal-Quality: original`. `apple` (agent 1.0.77+) turns Ogg and Opus, which iPhones can't play, into FLAC
  (`X-Signal-Quality: 16-44`) and sends everything else as it is.
- `GET /api/art/:id?kind=cover|poster|backdrop|thumb` — image (embedded cover art for tracks, folder.jpg/cover.jpg,
  poster.jpg/fanart.jpg next to videos, or Plex artwork). `404` when none.
- `GET /api/subtitle/:videoId/:subId` — WebVTT or SRT sidecar.
- `GET /api/lyrics/:id` →
  `{"lang":"es","lines":[{"t":0,"text":"Baja la marea"}],"translation":[{"t":0,"text":"The tide goes out"}],"synced":true}`
  (`t` in seconds, float). Sources: `<file>.lrc` → embedded lyrics tag → none (`{"lines":[]}`).
  Translation from `<file>.en.lrc` if present.

### Copies for offline watching (agent 1.0.77+)
Apple devices only play MP4 with H.264 or HEVC, so the PC makes a finished file to download. Needs ffmpeg on the PC.
- `GET /api/offline/:id` (movie, episode or music video) → `{"choices":[{"id":"original","label":"Original","bytes":24100000000,"exact":false},
  {"id":"1080","label":"1080p","bytes":7600000000,"exact":false}]}`. `original` keeps the picture as it is (the file is repackaged, or sent
  untouched when `exact`), with its text subtitles inside, and is missing when Apple devices can't play the picture. `409 {"error":"no_ffmpeg|unreadable","message":"…"}`.
- `GET /api/offline/:id/file?q=<choice>` → the file, with Range support. **Answers only when the copy is ready**, which can take a long time,
  so allow for a long wait; asking is what starts it. Copies are made one at a time. `409 {"error":"…","message":"…"}` when it can't be made.
- `GET /api/offline/:id/status?q=<choice>` → `{"state":"none|queued|preparing|ready|failed","progress":0.42,"bytes":0,"error":null}`.
- `POST /api/offline/:id/done?q=<choice>` → `{"ok":true}`: this device has the file or doesn't want it. The copy is deleted when no other
  device wants it; otherwise after 48 hours, or after 10 minutes if it's unfinished and nobody is waiting.

### Converting video while it plays (agent 1.0.74+)
Needs ffmpeg + ffprobe on the PC (the Windows agent installs them itself).
- `GET /api/play/:id` (movie, episode or music video) → `{"canConvert":true,"webSafe":false,"durationMs":7440000,"width":3840,"height":2160,
  "hdr":true,"videoCodec":"hevc","container":"MKV","kbps":24000,"audio":[{"index":0,"label":"English · 5.1","language":"eng","codec":"eac3","channels":6,"default":true}],
  "qualities":[{"id":"1080","label":"1080p","kbps":8192}],"subtitles":[{"id":"e0","language":"eng","label":"English","format":"vtt","url":"/api/subtitle/m1/e0"}]}`.
  `webSafe` = browsers and Chromecast play the file as it is. `subtitles` are the text subtitles inside the file (converted to WebVTT on
  first use, which reads the whole file). `{"canConvert":false}` when ffmpeg is missing or the file can't be read.
- `GET /api/hls/:id/index.m3u8?q=1080|720|480&a=<audio index>&start=<seconds>` → an HLS playlist of the whole video: 4-second
  fragmented-MP4 pieces, H.264 + stereo AAC, HDR mapped to normal brightness. `start` only says where playback will begin.
  The piece addresses in it (`init.mp4`, `<n>.m4s`) carry the token. Pieces are made when asked for, in any order; seeking restarts
  the conversion there. Nothing is written to disk, and an unused conversion stops after 90 seconds. These send `Access-Control-Allow-Origin: *`.

### Edits and sync
- `POST /api/lyrics/:id` body `{"lrc":"[00:01.00]First line\n[00:03.50]Second line"}` → `{"ok":true}`.
  Writes `<song>.lrc` next to the file (an existing one is kept once as `<song>.lrc.bak`). Used by the phone's
  lyrics editor (paste + tap-to-sync). `400` for an empty body, `404` for unknown ids.
- `POST /api/art/:id` (id = any song in the album) raw `image/jpeg` or `image/png` body → `{"ok":true}`. Saves `cover.jpg`/`cover.png`
  in the song's folder (existing cover/folder images kept once as `.bak`).
- `POST /api/tags/:id` body `{"artist":"Glass Orchard","baseMtime":1790000000000}` (also accepts `title`, `album`, `albumArtist`,
  `genre` — `;`-separated, `year`, `track`, `disc`) →
  `200 {"ok":true,"mtime":<new mtime>}`; `409 {"error":"conflict","pcArtist":"…"}` when the file's mtime differs from
  `baseMtime` and the PC-side value differs. Send `"force":true` to overwrite.
- `POST /api/suggest-artists` body `{"trackId":"…","prompt":"a duo from a rainy port city"}` →
  `[{"name":"Glass Orchard","why":"Mood · dream pop, slow","kind":"mood"}]`.
- `POST /api/upload?library=<id>&name=<file name>` raw body → `{"ok":true,"id":"<new track id>"}`.
- `POST /api/progress` body `{"id":"m1","positionMs":123000,"watched":false}` → `{"ok":true}`
  (forwarded to Plex when configured). Other files of the same movie (same title, year and length) get the same place.
  Optional `"at"` (ms since 1970, agent 1.0.77+): when it was watched, for progress sent later. Ignored if the agent has something newer
  (`{"ok":true,"newer":true}`).
- `GET /api/activity` → `[{"id":"j1","kind":"scan|tag|upload|plex","title":"…","detail":"…","state":"queued|running|done|failed","progress":0.62}]`.
- `POST /api/rescan` → `{"ok":true}` starts a library rescan.

### Movie & TV details (agent 1.0.70+)
- `GET /api/metadata` → `{"tmdb":true,"plex":false,"prefer":"plex|tmdb"}`. With a TMDB key the agent looks up
  movies, shows and episodes itself (cached in `dataDir/tmdb.json`); `prefer:"tmdb"` makes those details win over Plex's.
- `POST /api/metadata` body `{"tmdbKey":"…"}` and/or `{"prefer":"tmdb"}` → `200 {"ok":true,…settings}`, or
  `400 {"ok":false,"message":"…"}` when TMDB rejects the key. An empty `tmdbKey` turns TMDB off.
- `GET /api/match/search?kind=movie|tv&q=<title>&year=<year>` → `[{"tmdbId":603,"title":"The Matrix","year":1999,"summary":"…","posterUrl":"https://image.tmdb.org/…"}]`;
  `409 {"error":"no_tmdb"}` without a key.
- `POST /api/match/:id` (movie or show id) body `{"tmdbId":603}` pins that title ("Fix match"); `{}` goes back to automatic.
- Watched state and resume points from Plex are copied into the agent's own progress the first time it sees them,
  so they survive turning Plex off. Episode/movie art from TMDB is served through `/api/art/...` like Plex art.

### Updates
- `GET /api/update` → `{"current":"1.0.4","latest":"1.0.5","available":true,"notes":"…","downloading":false,"error":null}`.
  Only the packaged Windows `SignalAgent.exe` updates itself; from source `available` is always `false`.
- `POST /api/update` → `200 {"ok":true}` when the download started (the agent restarts itself a few seconds later),
  or `409 {"ok":false,"error":"no_update"|"not_supported"}`. Downloads are verified against the release's
  `SignalAgent.exe.sha256` asset (`<hex>  SignalAgent.exe`); releases without it are refused.
