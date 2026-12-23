import SwiftUI

// MARK: Connecting

struct PairView: View {
    @Environment(AppModel.self) private var app
    @State private var finder = PCFinder()
    @State private var typed = ""
    @State private var code: String?
    @State private var problem: String?
    @State private var task: Task<Void, Never>?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                Text("Signal").font(.ui(44, .bold, relativeTo: .largeTitle))
                if let code {
                    Text("Check for this code on \(app.pcName) and click Approve").font(.ui(17)).foregroundStyle(Color.muted)
                    Text(code).font(.ui(54, .bold)).monospacedDigit().kerning(6).minimumScaleFactor(0.5).lineLimit(1)
                    Text("It's in the Signal Agent window. A phone that's already paired can approve it too.").foregroundStyle(Color.muted)
                    Button("Cancel") { task?.cancel(); self.code = nil }.buttonStyle(Pill())
                } else {
                    Text("Your music, movies and shows, from your PC.").font(.ui(17)).foregroundStyle(Color.muted)
                    if let problem { Text(problem).padding(16).frame(maxWidth: .infinity, alignment: .leading).background(Color.card, in: .rect(cornerRadius: 18)) }
                    ForEach(finder.found) { pc in
                        Button { connect(pc.address) } label: {
                            HStack {
                                VStack(alignment: .leading) { Text(pc.id).font(.ui(19, .bold)); Text(pc.address).font(.ui(14)) }
                                Spacer()
                                Image(systemName: "arrow.right").font(.system(size: 18, weight: .bold))
                            }.padding(20)
                        }.buttonStyle(TileButton(accented: true))
                    }
                    if finder.found.isEmpty { HStack(spacing: 10) { ProgressView(); Text("Looking for your PC on this Wi-Fi…").foregroundStyle(Color.muted) } }
                    Text("Or type the address from the Signal Agent window").font(.ui(15, .semibold)).padding(.top, 8)
                    TextField("192.168.1.20:8765", text: $typed)
                        .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled().submitLabel(.go).onSubmit { connect(typed) }
                        .padding(.horizontal, 20).frame(minHeight: 52).background(Color.card, in: .capsule)
                    Button("Connect") { connect(typed) }.buttonStyle(Pill(.accent)).disabled(typed.isEmpty).opacity(typed.isEmpty ? 0.5 : 1)
                    Text("Away from home, use the PC's Tailscale address, with Tailscale on here too.").font(.ui(13)).foregroundStyle(Color.muted)
                }
            }
            .padding(28).frame(maxWidth: 520, alignment: .leading).frame(maxWidth: .infinity)
        }
        .onAppear { finder.start() }
        .onDisappear { finder.stop(); task?.cancel() }
    }

    private func connect(_ address: String) {
        guard !address.isEmpty else { return }
        problem = nil
        task?.cancel()
        task = Task {
            let p = await app.pair(with: address) { code = $0 }
            guard !Task.isCancelled else { return }
            problem = p; code = nil
        }
    }
}

struct TileButton: ButtonStyle {
    var accented = false
    @Environment(\.accent) private var accent
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.frame(maxWidth: .infinity, alignment: .leading)
            .foregroundStyle(accented ? accent.on : Color.fg)
            .background(accented ? accent.fill : Color.card, in: .rect(cornerRadius: 24))
            .contentShape(.rect(cornerRadius: 24)).opacity(configuration.isPressed ? 0.8 : 1)
    }
}

// MARK: Shared pieces

struct Page<Content: View>: View {
    var title: String?
    @ViewBuilder let content: Content
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                if let title { Text(title).font(.ui(34, .bold, relativeTo: .largeTitle)).kerning(-1).accessibilityAddTraits(.isHeader); OfflineBar() }
                content
            }
            .padding(.horizontal, 16).padding(.vertical, 14).frame(maxWidth: .infinity, alignment: .leading)
        }
        .scrollIndicators(.hidden)
    }
}

struct Shelf<Content: View>: View {
    let title: String
    @ViewBuilder let content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(title).font(.ui(20, .bold, relativeTo: .title3)).accessibilityAddTraits(.isHeader)
            ScrollView(.horizontal) { LazyHStack(alignment: .top, spacing: 12) { content } }.scrollIndicators(.hidden).scrollClipDisabled()
        }
    }
}

struct Card: View {
    let title: String
    var detail = ""
    let art: String?
    var ratio: CGFloat = 2 / 3
    var progress = 0.0
    var watched = false
    /// What it plays; faint when none of it is here and the PC can't be reached.
    var plays: [String] = []
    let action: () -> Void
    @Environment(AppModel.self) private var app
    @Environment(\.accent) private var accent

    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 3) {
                Art(path: art, title: title).aspectRatio(ratio, contentMode: .fit)
                    .overlay(alignment: .bottom) { if progress > 0 { Bar(value: progress).padding(8) } }
                    .overlay(alignment: .topTrailing) {
                        if watched { Image(systemName: "checkmark").font(.system(size: 11, weight: .bold)).foregroundStyle(accent.on).frame(width: 22, height: 22).background(accent.fill, in: .circle).padding(7) }
                    }
                    .clipShape(.rect(cornerRadius: 16)).padding(.bottom, 5)
                Text(title).font(.ui(15, .semibold)).lineLimit(1)
                if !detail.isEmpty { Text(detail).font(.ui(13)).foregroundStyle(Color.muted).lineLimit(1) }
            }.contentShape(.rect)
        }
        .buttonStyle(.plain).opacity(app.offline && app.missing(plays) ? 0.4 : 1)
        .accessibilityValue(watched ? "Watched" : "")
    }
}

struct Bar: View {
    let value: Double
    @Environment(\.accent) private var accent
    var body: some View {
        GeometryReader { g in
            Capsule().fill(.white.opacity(0.35)).overlay(alignment: .leading) { Capsule().fill(accent.fill).frame(width: g.size.width * value) }
        }.frame(height: 4)
    }
}

struct Tabs: View {
    let all: [String]
    @Binding var on: String
    var body: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) { ForEach(all, id: \.self) { t in Button(t) { on = t }.buttonStyle(Pill(t == on ? .on : .plain)).accessibilityAddTraits(t == on ? .isSelected : []) } }
        }.scrollIndicators(.hidden).scrollClipDisabled()
    }
}

struct SongRow: View {
    let track: Track
    var number: Int?
    let play: () -> Void
    @Environment(AppModel.self) private var app
    @Environment(MusicPlayer.self) private var music
    @Environment(\.accent) private var accent

    var body: some View {
        let on = music.current?.id == track.id
        Button(action: play) {
            HStack(spacing: 12) {
                if let number { Text("\(number)").font(.ui(15)).monospacedDigit().foregroundStyle(Color.muted).frame(width: 28) } else { Art(path: track.art, title: "").frame(width: 48, height: 48).clipShape(.rect(cornerRadius: 10)) }
                VStack(alignment: .leading, spacing: 2) {
                    Text(track.title).font(.ui(16, .semibold)).foregroundStyle(on ? accent.line : Color.fg).lineLimit(1)
                    let under = [track.artist, number == nil ? track.album : nil].compactMap { $0 }.joined(separator: " · ")
                    if !under.isEmpty { Text(under).font(.ui(13)).foregroundStyle(Color.muted).lineLimit(1) }
                }
                Spacer(minLength: 0)
                if app.downloads.items[track.id]?.state == .done { Image(systemName: "arrow.down.circle.fill").font(.system(size: 13)).foregroundStyle(Color.muted).accessibilityLabel("Downloaded") }
                if track.seconds > 0 { Text(clock(track.seconds)).font(.ui(13)).monospacedDigit().foregroundStyle(Color.muted) }
            }.padding(.vertical, 6).frame(minHeight: 44).contentShape(.rect)
        }.buttonStyle(.plain).opacity(app.missing([track.id]) ? 0.4 : 1).disabled(app.missing([track.id]))
        .contextMenu {
            if app.downloads.items[track.id] == nil { Button("Download", systemImage: "arrow.down") { app.downloads.add([Download(track)]) } } else { Button("Remove download", systemImage: "trash", role: .destructive) { app.downloads.remove([track.id]) } }
        }
    }
}

func grid(_ min: CGFloat) -> [GridItem] { [GridItem(.adaptive(minimum: min), spacing: 12, alignment: .top)] }

extension Array {
    func newest(_ added: (Element) -> Double) -> [Element] { sorted { added($0) > added($1) } }
}

/// "The Ballast" sorts under B.
func byTitle(_ a: String, _ b: String) -> Bool {
    func bare(_ s: String) -> String { s.replacing(#/^(the|a|an)\s+/#.ignoresCase(), with: "") }
    return bare(a).localizedStandardCompare(bare(b)) == .orderedAscending
}

// MARK: Home

struct HomePage: View {
    @Environment(AppModel.self) private var app
    @Environment(MusicPlayer.self) private var music
    @Environment(Nav.self) private var nav
    @Environment(\.accent) private var accent
    @Environment(\.horizontalSizeClass) private var width

    var body: some View {
        let going = app.continuing
        Page {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 0) {
                    Text(greeting).foregroundStyle(Color.muted)
                    Text("What's on?").font(.ui(34, .bold, relativeTo: .largeTitle)).kerning(-1).accessibilityAddTraits(.isHeader)
                }
                Spacer()
                if width != .regular {
                    Button { nav.section = .settings } label: { Image(systemName: "gearshape.fill").font(.system(size: 17, weight: .semibold)).frame(width: 46, height: 46).background(Color.card, in: .circle) }
                        .buttonStyle(.plain).accessibilityLabel("Settings")
                }
            }
            OfflineBar()
            Button { nav.query = ""; nav.section = .search } label: {
                HStack(spacing: 12) { Image(systemName: "sparkle.magnifyingglass"); Text("Ask Signal: something short and funny").lineLimit(1); Spacer(minLength: 0) }
                    .font(.ui(15, .medium)).foregroundStyle(Color.muted).padding(.horizontal, 18).frame(minHeight: 50).background(Color.card, in: .capsule).contentShape(.capsule)
            }.buttonStyle(.plain)
            // Tiles of different sizes, side by side when there's room.
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 12) { hero(going.first).frame(minWidth: 380); VStack(spacing: 12) { musicTile; newTile }.frame(width: 220) }.frame(height: 340)
                VStack(spacing: 12) { hero(going.first).frame(height: 250); HStack(spacing: 12) { musicTile; newTile }.frame(height: 164) }
            }
            if going.count > 1 {
                Shelf(title: "Continue watching") {
                    ForEach(going.dropFirst().prefix(20)) { w in Card(title: w.title, detail: w.detail, art: w.art, ratio: 16 / 9, progress: w.progress, plays: [w.id]) { nav.video = VideoRequest(id: w.id) }.frame(width: 230) }
                }
            }
            let movies = app.saved.compactMap { app.entry($0) }, shows = app.saved.compactMap { app.show($0) }
            if !movies.isEmpty || !shows.isEmpty {
                Shelf(title: "Saved") { ForEach(app.saved, id: \.self) { id in if let m = app.entry(id) { MovieCard(movie: m).frame(width: 128) } else if let s = app.show(id) { ShowCard(show: s).frame(width: 128) } } }
            }
            if !app.catalog.movies.isEmpty { Shelf(title: "New movies") { ForEach(app.catalog.movies.newest { $0.addedAt ?? 0 }.prefix(20)) { m in MovieCard(movie: m).frame(width: 128) } } }
            if !app.catalog.shows.isEmpty { Shelf(title: "New episodes") { ForEach(app.catalog.shows.newest(\.addedAt).prefix(20)) { s in ShowCard(show: s).frame(width: 128) } } }
            if !app.albums.isEmpty { Shelf(title: "New music") { ForEach(app.albums.newest(\.addedAt).prefix(20)) { a in AlbumCard(album: a).frame(width: 150) } } }
        }
        .refreshable { await app.load() }
    }

    private var greeting: String {
        let h = Calendar.current.component(.hour, from: .now)
        return "\(Date.now.formatted(.dateTime.weekday(.wide))) \(h < 5 ? "night" : h < 12 ? "morning" : h < 18 ? "afternoon" : "evening")"
    }

    @ViewBuilder private func hero(_ w: AppModel.WatchCard?) -> some View {
        let fresh = app.catalog.movies.max { ($0.addedAt ?? 0) < ($1.addedAt ?? 0) }
        if let c = w ?? fresh.map({ .init(id: $0.id, title: $0.title, detail: ($0.durationMs ?? 0) >= 60_000 ? minutes($0.durationMs!) : $0.year.map(String.init) ?? "", art: $0.backdropUrl ?? $0.posterUrl, progress: 0, at: 0) }) {
            Button { nav.video = VideoRequest(id: c.id) } label: {
                Art(path: c.art, title: "")
                    .overlay { LinearGradient(colors: [.clear, .black.opacity(0.85)], startPoint: .init(x: 0.5, y: 0.2), endPoint: .bottom) }
                    .overlay(alignment: .bottom) {
                        HStack(alignment: .bottom, spacing: 14) {
                            VStack(alignment: .leading, spacing: 6) {
                                Text(w == nil ? "New" : "Continue").font(.ui(13, .semibold)).padding(.horizontal, 12).padding(.vertical, 6).background(.black.opacity(0.6), in: .capsule)
                                Text(c.title).font(.ui(28, .bold, relativeTo: .title)).kerning(-0.8).lineLimit(2).minimumScaleFactor(0.7)
                                Text(c.detail).font(.ui(15)).lineLimit(1)
                                if c.progress > 0 { Bar(value: c.progress) }
                            }.foregroundStyle(.white)
                            Spacer(minLength: 0)
                            Image(systemName: "play.fill").font(.system(size: 20)).foregroundStyle(accent.on).frame(width: 54, height: 54).background(accent.fill, in: .circle)
                        }.padding(18)
                    }
                    .clipShape(.rect(cornerRadius: 26)).contentShape(.rect)
            }.buttonStyle(.plain).accessibilityLabel("Play \(c.title), \(c.detail)")
        }
    }

    private var musicTile: some View {
        Button { if music.current == nil { music.play(app.catalog.tracks, shuffled: true) } else { nav.nowPlaying = true } } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text(music.current == nil ? "Music" : "Playing").font(.ui(13))
                Spacer()
                Text(music.current?.title ?? "Shuffle all").font(.ui(19, .bold)).lineLimit(1)
                Text(music.current?.artist ?? plural(app.catalog.tracks.count, "song")).font(.ui(14)).lineLimit(1)
                Image(systemName: music.current == nil ? "shuffle" : "music.note").font(.system(size: 16, weight: .bold)).foregroundStyle(accent.fill).frame(width: 42, height: 42).background(accent.on, in: .circle).padding(.top, 6)
            }.padding(16).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        }.buttonStyle(TileButton(accented: true))
    }

    private var newTile: some View {
        let week = Date().timeIntervalSince1970 * 1000 - 7 * 864e5
        let songs = app.catalog.tracks.count { ($0.addedAt ?? 0) > week }
        let movies = app.catalog.movies.count { ($0.addedAt ?? 0) > week }
        let episodes = app.catalog.shows.flatMap(\.episodes).count { ($0.addedAt ?? 0) > week }
        let parts = [(songs, "song"), (movies, "movie"), (episodes, "episode")].filter { $0.0 > 0 }.map { plural($0.0, $0.1) }
        return VStack(alignment: .leading, spacing: 2) {
            Text("New this week").font(.ui(13)).foregroundStyle(Color.muted)
            Spacer()
            Text("\(songs + movies + episodes)").font(.ui(44, .bold)).kerning(-2).lineLimit(1).minimumScaleFactor(0.5)
            Text(parts.isEmpty ? "Nothing new" : parts.joined(separator: " · ")).font(.ui(13)).foregroundStyle(Color.muted).lineLimit(2)
        }
        .padding(16).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .background(Color.card, in: .rect(cornerRadius: 24)).accessibilityElement(children: .combine)
    }
}

struct MovieCard: View {
    let movie: Movie
    @Environment(Nav.self) private var nav
    var body: some View { Card(title: movie.title, detail: movie.year.map(String.init) ?? "", art: movie.posterUrl, progress: movie.progress, watched: movie.watched == true, plays: movie.all.map(\.id)) { nav.open(.movie(movie.id)) } }
}

struct ShowCard: View {
    let show: Show
    @Environment(AppModel.self) private var app
    @Environment(Nav.self) private var nav
    var body: some View { Card(title: show.title, detail: plural(show.seasons.count, "season"), art: show.posterUrl, plays: app.offline ? show.episodes.map(\.id) : []) { nav.open(.show(show.id)) } }
}

struct AlbumCard: View {
    let album: Album
    @Environment(AppModel.self) private var app
    @Environment(Nav.self) private var nav
    var body: some View { Card(title: album.title, detail: album.artist ?? "", art: album.art, ratio: 1, plays: app.offline ? album.tracks.map(\.id) : []) { nav.open(.album(album.id)) } }
}

extension Nav {
    func open(_ r: Route) { if path.last != r { path.append(r) } }
}

// MARK: Library

struct MusicPage: View {
    @Environment(AppModel.self) private var app
    @Environment(MusicPlayer.self) private var music
    @Environment(Nav.self) private var nav

    var body: some View {
        @Bindable var nav = nav
        let here = app.downloads.items.values.filter { $0.kind == .song && $0.state == .done }
        Page(title: "Music") {
            Button { music.play(app.catalog.tracks, shuffled: true) } label: { Label("Shuffle all", systemImage: "shuffle") }.buttonStyle(Pill(.accent))
            Tabs(all: ["Recently added", "Albums", "Artists", "Songs"] + (app.catalog.videos.isEmpty ? [] : ["Videos"]) + (here.isEmpty ? [] : ["Downloaded"]), on: $nav.musicTab)
            switch nav.musicTab {
            case "Artists":
                LazyVStack(spacing: 4) {
                    ForEach(app.artists) { a in
                        Button { nav.open(.artist(a.id)) } label: {
                            HStack(spacing: 14) {
                                Art(path: a.art, title: "").frame(width: 52, height: 52).clipShape(.circle)
                                VStack(alignment: .leading) { Text(a.name).font(.ui(16, .semibold)).lineLimit(1); Text(plural(a.tracks.count, "song")).font(.ui(13)).foregroundStyle(Color.muted) }
                                Spacer()
                            }.padding(.vertical, 5).contentShape(.rect)
                        }.buttonStyle(.plain)
                    }
                }
            case "Songs": SongList(tracks: app.catalog.tracks.sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending })
            case "Downloaded":
                let ids = Set(here.map(\.id))
                SongList(tracks: app.catalog.tracks.filter { ids.contains($0.id) }.sorted { ($0.albumKey, $0.disc ?? 1, $0.track ?? 999) < ($1.albumKey, $1.disc ?? 1, $1.track ?? 999) })
            case "Videos":
                LazyVGrid(columns: grid(220), spacing: 18) {
                    ForEach(app.catalog.videos.sorted { byTitle($0.title, $1.title) }) { v in
                        Card(title: v.title, detail: v.artist ?? "", art: v.hasArt == true ? "/api/art/\(v.id)?kind=thumb" : nil, ratio: 16 / 9, plays: [v.id]) { nav.video = VideoRequest(id: v.id) }
                            .overlay(alignment: .topTrailing) { DownloadButton(items: [Download(v)], small: true).background(Color.card.opacity(0.9), in: .circle).padding(6) }
                    }
                }
            default: LazyVGrid(columns: grid(150), spacing: 18) { ForEach(nav.musicTab == "Recently added" ? app.albums.newest(\.addedAt) : app.albums) { AlbumCard(album: $0) } }
            }
        }.refreshable { await app.load() }
    }
}

struct SongList: View {
    let tracks: [Track]
    var numbered = false
    @Environment(MusicPlayer.self) private var music
    var body: some View {
        LazyVStack(spacing: 0) {
            ForEach(Array(tracks.enumerated()), id: \.element.id) { i, t in SongRow(track: t, number: numbered ? t.track ?? i + 1 : nil) { music.play(tracks, at: i) } }
        }
    }
}

struct PlayButtons: View {
    let tracks: [Track]
    @Environment(AppModel.self) private var app
    @Environment(MusicPlayer.self) private var music
    var body: some View {
        let gone = app.offline && app.missing(tracks.map(\.id))
        HStack {
            Button { music.play(tracks) } label: { Label("Play", systemImage: "play.fill") }.buttonStyle(Pill(.accent))
            Button { music.play(tracks, shuffled: true) } label: { Label("Shuffle", systemImage: "shuffle") }.buttonStyle(Pill())
        }.disabled(gone).opacity(gone ? 0.4 : 1)
    }
}

struct AlbumPage: View {
    let id: String
    @Environment(AppModel.self) private var app
    @Environment(Nav.self) private var nav
    var body: some View {
        Page {
            if let a = app.albums.first(where: { $0.id == id }) {
                Art(path: a.art, title: a.title).aspectRatio(1, contentMode: .fit).clipShape(.rect(cornerRadius: 24)).frame(maxWidth: 320)
                VStack(alignment: .leading, spacing: 4) {
                    Text(a.title).font(.ui(30, .bold, relativeTo: .title)).kerning(-0.8)
                    if let n = a.artist { Button(n) { nav.open(.artist(n.lowercased())) }.buttonStyle(.plain).font(.ui(17, .semibold)) }
                    Text([a.year.map(String.init), plural(a.tracks.count, "song"), minutes(a.tracks.compactMap(\.durationMs).reduce(0, +))].compactMap { $0 }.joined(separator: " · ")).foregroundStyle(Color.muted)
                }
                PlayButtons(tracks: a.tracks)
                DownloadButton(items: a.tracks.map(Download.init), what: a.tracks.count > 1 ? "album" : nil)
                SongList(tracks: a.tracks, numbered: true)
            } else { Gone() }
        }
    }
}

struct ArtistPage: View {
    let id: String
    @Environment(AppModel.self) private var app
    var body: some View {
        let albums = app.albums.filter { ($0.artist ?? "").lowercased() == id }
        let artist = app.artists.first { $0.id == id }
        let tracks = artist?.tracks ?? albums.flatMap(\.tracks)
        Page(title: artist?.name ?? albums.first?.artist) {
            if tracks.isEmpty { Gone() } else {
                PlayButtons(tracks: tracks)
                if !albums.isEmpty { Shelf(title: "Albums") { ForEach(albums) { AlbumCard(album: $0).frame(width: 150) } } }
                Text("Songs").font(.ui(20, .bold))
                SongList(tracks: tracks)
            }
        }
    }
}

struct Gone: View { var body: some View { Text("That isn't in your library any more.").foregroundStyle(Color.muted).padding(.top, 40) } }

struct Empty: View {
    let what: String
    @Environment(AppModel.self) private var app
    var body: some View { Text("No \(what) yet. Add a folder in the Signal Agent window on \(app.pcName).").foregroundStyle(Color.muted) }
}

struct MoviesPage: View {
    @Environment(AppModel.self) private var app
    @SceneStorage("movieSort") private var sort = "A–Z"
    var body: some View {
        let all = app.catalog.movies
        Page(title: "Movies") {
            Tabs(all: ["A–Z", "Recently added", "Unwatched"], on: $sort)
            if all.isEmpty { Empty(what: "movies") }
            LazyVGrid(columns: grid(108), spacing: 18) {
                ForEach(sort == "Recently added" ? all.newest { $0.addedAt ?? 0 } : all.filter { sort != "Unwatched" || $0.watched != true }.sorted { byTitle($0.title, $1.title) }) { MovieCard(movie: $0) }
            }
        }.refreshable { await app.load() }
    }
}

struct ShowsPage: View {
    @Environment(AppModel.self) private var app
    var body: some View {
        Page(title: "TV Shows") {
            if app.catalog.shows.isEmpty { Empty(what: "shows") }
            LazyVGrid(columns: grid(108), spacing: 18) { ForEach(app.catalog.shows.sorted { byTitle($0.title, $1.title) }) { ShowCard(show: $0) } }
        }.refreshable { await app.load() }
    }
}

struct TitleHeader: View {
    let title: String
    let poster: String?
    let backdrop: String?
    let facts: [String]
    var certificate: String?
    var rating: Double?

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Art(path: backdrop ?? poster, title: title).frame(height: 230).clipShape(.rect(cornerRadius: 26))
            Text(title).font(.ui(32, .bold, relativeTo: .largeTitle)).kerning(-1).accessibilityAddTraits(.isHeader)
            HStack(spacing: 8) {
                Text(facts.joined(separator: " · ")).foregroundStyle(Color.muted)
                ForEach([certificate, rating.map { "★ " + $0.formatted(.number.precision(.fractionLength(1))) }].compactMap { $0 }, id: \.self) {
                    Text($0).font(.ui(13, .semibold)).fixedSize().padding(.horizontal, 10).padding(.vertical, 4).background(Color.art, in: .capsule)
                }
            }
        }
    }
}

struct MoviePage: View {
    let id: String
    @Environment(AppModel.self) private var app
    @Environment(Nav.self) private var nav
    @State private var picked: String?
    var body: some View {
        Page {
            if let e = app.entry(id) {
                let m = e.all.first { $0.id == picked } ?? (app.offline ? e.all.first { app.downloads.has($0.id) } : nil) ?? e
                TitleHeader(title: m.title, poster: m.posterUrl, backdrop: m.backdropUrl, facts: [m.year.map(String.init), m.durationMs.map(minutes), m.genres?.prefix(2).joined(separator: ", ")].compactMap { $0 }.filter { !$0.isEmpty }, certificate: m.certificate, rating: m.rating)
                Button { nav.video = VideoRequest(id: m.id) } label: { Label(m.started ? "Resume · \(m.left)" : "Play", systemImage: "play.fill") }.buttonStyle(Pill(.accent))
                let again = Button("From the start") { nav.video = VideoRequest(id: m.id, fromStart: true) }.buttonStyle(Pill())
                let mark = Button(m.watched == true ? "Mark unwatched" : "Mark watched") { app.saveProgress(m.id, positionMs: m.watched == true ? 0 : m.durationMs ?? 0, watched: m.watched != true) }.buttonStyle(Pill())
                // Two rows where one would cut the words off (the Duo's outer screen).
                ViewThatFits(in: .horizontal) {
                    HStack { if m.started { again }; mark; SaveButton(id: m.id) }
                    VStack(alignment: .leading) { HStack { if m.started { again }; SaveButton(id: m.id) }; mark }
                }
                DownloadButton(items: [Download(m)]).id(m.id)
                if e.all.count > 1 {
                    Text("Your copies").font(.ui(15, .semibold))
                    ScrollView(.horizontal) {
                        HStack(spacing: 8) { ForEach(e.all.sorted { $0.id < $1.id }) { c in Button(c.copyName) { picked = c.id }.buttonStyle(Pill(c.id == m.id ? .on : .plain)).accessibilityAddTraits(c.id == m.id ? .isSelected : []) } }
                    }.scrollIndicators(.hidden).scrollClipDisabled()
                }
                About(synopsis: m.synopsis, director: m.director, cast: m.cast)
            } else { Gone() }
        }
    }
}

struct About: View {
    let synopsis: String?
    var director: String?
    let cast: [String]?
    var body: some View {
        if let synopsis, !synopsis.isEmpty { Text(synopsis).font(.ui(16)).lineSpacing(3) }
        let people = [director.map { "Directed by \($0)" }, cast?.isEmpty == false ? "With " + cast!.prefix(8).joined(separator: ", ") : nil].compactMap { $0 }
        if !people.isEmpty { Text(people.joined(separator: "\n")).font(.ui(14)).foregroundStyle(Color.muted) }
    }
}

struct ShowPage: View {
    let id: String
    @Environment(AppModel.self) private var app
    @Environment(Nav.self) private var nav
    @State private var picked: String?

    var body: some View {
        Page {
            if let s = app.show(id) {
                let next = s.next
                let seasons = s.orderedSeasons
                let on = seasons.first { $0.name == picked } ?? seasons.first { $0.number == next?.season } ?? seasons.first
                TitleHeader(title: s.title, poster: s.posterUrl, backdrop: s.backdropUrl, facts: [s.year.map(String.init), plural(seasons.count, "season")].compactMap { $0 }, certificate: s.certificate, rating: s.rating)
                if let next { Button { nav.video = VideoRequest(id: next.id) } label: { Label("\(next.started ? "Resume" : "Play") S\(next.season) E\(next.episode)", systemImage: "play.fill") }.buttonStyle(Pill(.accent)) }
                SaveButton(id: s.id)
                About(synopsis: s.synopsis, cast: s.cast)
                if let on {
                    Tabs(all: seasons.map(\.name), on: Binding { on.name } set: { picked = $0 })
                    Text("\(on.episodes.count { $0.watched == true }) of \(on.episodes.count) watched").font(.ui(13)).foregroundStyle(Color.muted)
                    DownloadButton(items: on.episodes.sorted { $0.episode < $1.episode }.map { Download($0, of: s) }, what: on.name).id(on.name)
                    LazyVStack(spacing: 14) { ForEach(on.episodes.sorted { $0.episode < $1.episode }) { e in HStack(alignment: .top, spacing: 0) { EpisodeRow(episode: e); DownloadButton(items: [Download(e, of: s)], small: true) } } }
                }
            } else { Gone() }
        }
    }
}

struct EpisodeRow: View {
    let episode: Episode
    @Environment(AppModel.self) private var app
    @Environment(Nav.self) private var nav
    @Environment(\.accent) private var accent
    var body: some View {
        Button { nav.video = VideoRequest(id: episode.id) } label: {
            HStack(alignment: .top, spacing: 14) {
                Art(path: episode.thumbUrl, title: "E\(episode.episode)").frame(width: 136, height: 77)
                    .overlay(alignment: .bottom) { if episode.progress > 0 { Bar(value: episode.progress).padding(7) } }.clipShape(.rect(cornerRadius: 14))
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        if episode.watched == true { Image(systemName: "checkmark.circle.fill").foregroundStyle(accent.line).accessibilityLabel("Watched") }
                        Text(["E\(episode.episode)", episode.durationMs.map(minutes)].compactMap { $0 }.joined(separator: " · ")).foregroundStyle(Color.muted)
                    }.font(.ui(13))
                    Text(episode.title).font(.ui(16, .semibold)).lineLimit(2)
                    if let s = episode.summary { Text(s).font(.ui(13)).foregroundStyle(Color.muted).lineLimit(2) }
                }
                Spacer(minLength: 0)
            }.contentShape(.rect)
        }
        .buttonStyle(.plain).opacity(app.missing([episode.id]) ? 0.4 : 1)
        .contextMenu {
            Button(episode.watched == true ? "Mark unwatched" : "Mark watched") { app.saveProgress(episode.id, positionMs: episode.watched == true ? 0 : episode.durationMs ?? 0, watched: episode.watched != true) }
            Button("Play from the start") { nav.video = VideoRequest(id: episode.id, fromStart: true) }
        }
    }
}

// MARK: Search

struct SearchPage: View {
    @Environment(AppModel.self) private var app
    @Environment(Nav.self) private var nav
    @FocusState private var typing: Bool

    var body: some View {
        @Bindable var nav = nav
        let words = nav.query.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil).split(separator: " ")
        func hit(_ fields: [String?]) -> Bool {
            let s = fields.compactMap { $0 }.joined(separator: " ").folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil)
            return words.allSatisfy { s.contains($0) }
        }
        return Page(title: "Search") {
            HStack(spacing: 12) {
                Image(systemName: "magnifyingglass")
                TextField("Ask Signal, or search", text: $nav.query).focused($typing).autocorrectionDisabled().submitLabel(.search)
                if !nav.query.isEmpty { Button { nav.query = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Color.muted).frame(width: 36, height: 36) }.buttonStyle(.plain).accessibilityLabel("Clear") }
            }.padding(.horizontal, 18).frame(minHeight: 52).background(Color.card, in: .capsule)
            if words.isEmpty {
                Text("Ask for what you're in the mood for, or type a title, artist, actor or genre.").foregroundStyle(Color.muted)
                VStack(alignment: .leading, spacing: 10) { ForEach(Ask.examples, id: \.self) { e in Button(e) { typing = false; nav.query = e }.buttonStyle(Pill()) } }
            } else {
                let c = app.catalog
                let ask = Ask.parse(nav.query, movies: c.movies, shows: c.shows, tracks: c.tracks, currentYear: Calendar.current.component(.year, from: .now))
                if let ask { AskSection(ask: ask, results: Ask.run(ask, movies: c.movies, shows: c.shows, tracks: c.tracks)) }
                let movies = app.catalog.movies.filter { hit([$0.title, $0.director] + ($0.cast ?? []) + ($0.genres ?? [])) }
                let shows = app.catalog.shows.filter { hit([$0.title] + ($0.cast ?? []) + ($0.genres ?? [])) }
                let albums = app.albums.filter { hit([$0.title, $0.artist]) }
                let songs = Array(app.catalog.tracks.filter { hit([$0.title, $0.artist, $0.album]) }.prefix(60))
                if ask == nil, movies.isEmpty && shows.isEmpty && albums.isEmpty && songs.isEmpty { Text("Nothing for “\(nav.query)”.").foregroundStyle(Color.muted) }
                if ask != nil, !(movies.isEmpty && shows.isEmpty && albums.isEmpty && songs.isEmpty) { Text("With those words").font(.ui(24, .bold)).padding(.top, 10) }
                if !movies.isEmpty { Shelf(title: "Movies") { ForEach(movies.prefix(40)) { MovieCard(movie: $0).frame(width: 128) } } }
                if !shows.isEmpty { Shelf(title: "Shows") { ForEach(shows.prefix(40)) { ShowCard(show: $0).frame(width: 128) } } }
                if !albums.isEmpty { Shelf(title: "Albums") { ForEach(albums.prefix(30)) { AlbumCard(album: $0).frame(width: 150) } } }
                if !songs.isEmpty { Text("Songs").font(.ui(20, .bold)); SongList(tracks: songs) }
            }
        }
        .scrollDismissesKeyboard(.immediately)
        .onAppear { if nav.query.isEmpty { typing = true } }
    }
}

/// What Ask Signal understood, and what fits.
struct AskSection: View {
    let ask: AskIntent
    let results: AskResults
    @Environment(MusicPlayer.self) private var music
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(results.isEmpty ? "Nothing fits that" : "Ask Signal").font(.ui(24, .bold)).accessibilityAddTraits(.isHeader)
            Text(Ask.describe(ask)).font(.ui(14)).foregroundStyle(Color.muted)
        }
        if !results.movies.isEmpty { Shelf(title: "Movies") { ForEach(results.movies) { MovieCard(movie: $0).frame(width: 128) } } }
        if !results.shows.isEmpty { Shelf(title: "Shows") { ForEach(results.shows) { ShowCard(show: $0).frame(width: 128) } } }
        if !results.songs.isEmpty {
            HStack {
                Button { music.play(results.songs) } label: { Label("Play", systemImage: "play.fill") }.buttonStyle(Pill(.accent))
                Button { music.play(results.songs, shuffled: true) } label: { Label("Shuffle", systemImage: "shuffle") }.buttonStyle(Pill())
            }
            SongList(tracks: results.songs)
        }
    }
}

// MARK: Settings

struct SettingsPage: View {
    @Environment(AppModel.self) private var app
    @Environment(Nav.self) private var nav
    @State private var asking = false

    var body: some View {
        @Bindable var app = app
        Page(title: "Settings") {
            box("Theme") {
                HStack { ForEach([("system", "Match device"), ("dark", "Dark"), ("light", "Light")], id: \.0) { k, l in Button(l) { app.theme = k }.buttonStyle(Pill(app.theme == k ? .on : .plain)).accessibilityAddTraits(app.theme == k ? .isSelected : []) } }
            }
            box("Accent colour") {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 46), spacing: 8)], alignment: .leading, spacing: 8) {
                    ForEach(Accent.all) { a in
                        Button { app.accentKey = a.id } label: {
                            Circle().fill(a.fill).padding(5).overlay { if app.accentKey == a.id { Circle().strokeBorder(Color.fg, lineWidth: 3) } }.frame(width: 46, height: 46)
                        }.buttonStyle(.plain).accessibilityLabel(a.id.capitalized).accessibilityAddTraits(app.accentKey == a.id ? .isSelected : [])
                    }
                }.frame(maxWidth: 420)
            }
            box("Downloads") {
                @Bindable var dl = app.downloads
                Text(dl.items.isEmpty ? "Nothing on this \(device) yet" : "\(plural(dl.items.count, "item")) · \(size(dl.used))").foregroundStyle(Color.muted)
                VStack(spacing: 4) {
                    Toggle("Only on Wi-Fi", isOn: $dl.wifiOnly).frame(minHeight: 44)
                    Toggle("Songs in CD quality, to save space", isOn: $dl.cdSongs).frame(minHeight: 44)
                }.tint(Accent.of(app.accentKey).line).padding(.horizontal, 18).padding(.vertical, 6).background(Color.card, in: .rect(cornerRadius: 24)).frame(maxWidth: 420)
                Text("For downloads you start from now on.").font(.ui(13)).foregroundStyle(Color.muted)
                Button("See downloads") { nav.open(.downloads) }.buttonStyle(Pill())
            }
            box(app.pcName) {
                Text("\(plural(app.catalog.tracks.count, "song")) · \(plural(app.catalog.movies.count, "movie")) · \(plural(app.catalog.shows.count, "show"))").foregroundStyle(Color.muted)
                TextField("Address", text: $app.host).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .onSubmit { app.host = AppModel.address(app.host); Task { await app.load() } }
                    .padding(.horizontal, 18).frame(minHeight: 48).background(Color.card, in: .capsule).frame(maxWidth: 420)
                Text("Away from home, enter the PC's Tailscale address here, with Tailscale on.").font(.ui(13)).foregroundStyle(Color.muted)
                HStack {
                    Button("Refresh library") { Task { await app.load() } }.buttonStyle(Pill())
                    Button("Disconnect") { asking = true }.buttonStyle(Pill())
                }
            }
        }
        .confirmationDialog("Disconnect from \(app.pcName)?", isPresented: $asking, titleVisibility: .visible) { Button("Disconnect", role: .destructive) { app.disconnect() } } message: { Text("You'll need a new code from the PC to connect again. Your downloads stay on this \(device) and come back when you do.") }
    }

    private func box(_ title: String, @ViewBuilder _ content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 12) { Text(title).font(.ui(20, .bold)).accessibilityAddTraits(.isHeader); content() }.padding(.bottom, 10)
    }
}
