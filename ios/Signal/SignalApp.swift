import SwiftUI

@main
struct SignalApp: App {
    @State private var app: AppModel
    @State private var music: MusicPlayer
    @State private var nav = Nav()

    init() {
        let a = AppModel()
        _app = State(initialValue: a)
        _music = State(initialValue: MusicPlayer(app: a))
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(app).environment(music).environment(nav)
                .environment(\.accent, Accent.of(app.accentKey))
                .preferredColorScheme(app.theme == "dark" ? .dark : app.theme == "light" ? .light : nil)
                .font(.ui(15))
                .foregroundStyle(Color.fg)
        }
        .backgroundTask(.urlSession(Downloads.sessionID)) { await app.downloads.settle() }
    }
}

// MARK: Look (the same Tiles design as the Android app: Theme.kt)

struct Accent: Identifiable, Equatable {
    let id: String
    let fill: Color
    let on: Color
    /// Accent-coloured text and thin lines: darker in light mode, where the fill is too faint to read.
    let line: Color

    init(_ id: String, _ fill: UInt32, _ on: UInt32, _ dark: UInt32, _ light: UInt32) {
        self.id = id; self.fill = Color(hex: fill); self.on = Color(hex: on); line = Color(light: UIColor(hex: light), dark: UIColor(hex: dark))
    }

    static let all = [
        Accent("lime", 0xD4FF3A, 0x08080A, 0xD4FF3A, 0x4A6600), Accent("amber", 0xF2A93B, 0x1A1300, 0xF6B85A, 0x8F5400),
        Accent("orange", 0xFF6A3D, 0x1A0800, 0xFF8B66, 0xB8390E), Accent("pink", 0xFF5FA2, 0x1A0010, 0xFF8DBD, 0xB81A5E),
        Accent("violet", 0xA78BFA, 0x12052E, 0xBBA6FF, 0x6237D6), Accent("blue", 0x5B7BFF, 0xFFFFFF, 0x8EA2FF, 0x2E4CD1),
        Accent("mint", 0x3DDC97, 0x00261A, 0x6BE8B0, 0x0A7449),
    ]
    static func of(_ id: String) -> Accent { all.first { $0.id == id } ?? all[0] }
}

extension EnvironmentValues { @Entry var accent = Accent.all[0] }

extension UIColor {
    convenience init(hex: UInt32) { self.init(red: CGFloat(hex >> 16 & 255) / 255, green: CGFloat(hex >> 8 & 255) / 255, blue: CGFloat(hex & 255) / 255, alpha: 1) }
}

extension Color {
    init(hex: UInt32) { self.init(uiColor: UIColor(hex: hex)) }
    init(light: UIColor, dark: UIColor) { self.init(uiColor: UIColor { $0.userInterfaceStyle == .light ? light : dark }) }
    static let bg = Color(light: UIColor(hex: 0xF4F3F0), dark: UIColor(hex: 0x08080A))
    static let fg = Color(light: UIColor(hex: 0x111114), dark: UIColor(hex: 0xF5F5F7))
    static let card = Color(light: UIColor(hex: 0xFFFFFF), dark: UIColor(hex: 0x17171B))
    static let art = Color(light: UIColor(hex: 0xDEDBD4), dark: UIColor(hex: 0x26262C))
    static let muted = Color(light: UIColor(hex: 0x111114).withAlphaComponent(0.64), dark: UIColor(hex: 0xF5F5F7).withAlphaComponent(0.6))
}

extension Font {
    static func ui(_ size: CGFloat, _ weight: Font.Weight = .regular, relativeTo style: Font.TextStyle = .body) -> Font { .custom("Geist", size: size, relativeTo: style).weight(weight) }
}

// MARK: Where you are

enum Section: String, CaseIterable, Identifiable {
    case home = "Home", discover = "Discover", music = "Music", movies = "Movies", tv = "TV", search = "Search", settings = "Settings"
    var id: Self { self }
    /// One column has no room for all of them: there, Settings is the gear on Home.
    static let narrow = allCases.filter { $0 != .settings }
    var icon: String {
        switch self {
        case .home: "house.fill"
        case .discover: "sparkles"
        case .music: "music.note"
        case .movies: "film.fill"
        case .tv: "tv.fill"
        case .search: "magnifyingglass"
        case .settings: "gearshape.fill"
        }
    }
}

enum Route: Hashable { case movie(String), show(String), album(String), artist(String), downloads }

struct VideoRequest: Identifiable, Equatable { let id: String; var fromStart = false }

/// One place for navigation, used by both the one-column and the wide layout, so opening, closing or resizing keeps your spot.
@MainActor @Observable
final class Nav {
    var section = Section.home { didSet { if section != oldValue { path = [] } } }
    var path: [Route] = []
    var nowPlaying = false
    var video: VideoRequest?
    var query = ""
    var musicTab = "Albums"
    /// How often you've asked Discover for a new order.
    var shuffles = 0
    /// The Discover card you're on.
    var card: String?
}

struct RootView: View {
    @Environment(AppModel.self) fileprivate var app
    @Environment(MusicPlayer.self) fileprivate var music
    @Environment(Nav.self) fileprivate var nav
    @Environment(\.scenePhase) private var scene

    var body: some View {
        @Bindable var nav = nav
        ZStack {
            Color.bg.ignoresSafeArea()
            switch app.phase {
            case .welcome: PairView()
            case .loading:
                VStack(spacing: 14) { ProgressView(); Text("Loading from \(app.pcName)…").foregroundStyle(Color.muted) }
            case .unreachable:
                VStack(spacing: 14) {
                    Text("Can't reach \(app.pcName)").font(.ui(26, .bold))
                    Text("Check that the PC is on. Away from home, Tailscale needs to be on here and on the PC.").foregroundStyle(Color.muted).multilineTextAlignment(.center)
                    Button("Try again") { Task { await app.load() } }.buttonStyle(Pill(.accent))
                    Button("Connect again") { app.disconnect() }.buttonStyle(Pill())
                }.padding(30).frame(maxWidth: 460)
            case .ready: MainLayout()
            }
        }
        .task {
            #if DEBUG
            await openForTesting()
            #endif
            if app.phase == .loading { await app.load() }
        }
        .task(id: app.offline) { while app.offline, !Task.isCancelled { try? await Task.sleep(for: .seconds(30)); if app.offline, !Task.isCancelled { await app.load() } } }
        .onChange(of: scene) { old, new in if new == .active, old != .active, app.phase == .ready { Task { await app.load() } } }
        .onChange(of: app.phase) { _, p in if p == .welcome { music.stop(); nav.section = .home; nav.path = []; nav.nowPlaying = false } }
        .fullScreenCover(isPresented: $nav.nowPlaying) { NowPlayingView().environment(\.accent, Accent.of(app.accentKey)) }
        .fullScreenCover(item: $nav.video) { VideoScreen(request: $0).id($0.id).environment(\.accent, Accent.of(app.accentKey)) }
    }
}

#if DEBUG
extension RootView {
    /// Screenshots from the command line (ios/README.md): SIGNAL_TOKEN signs in, SIGNAL_OPEN picks what's on screen,
    /// for example "TV,show:<id>", "play,now" or "pair:192.168.1.20:8765". Not in release builds.
    private func openForTesting() async {
        let env = ProcessInfo.processInfo.environment
        if let t = env["SIGNAL_TOKEN"] { app.useForTesting(token: t); await app.load() }
        for step in (env["SIGNAL_OPEN"] ?? "").split(separator: ",").map(String.init) {
            let value = step.split(separator: ":", maxSplits: 1).last.map(String.init) ?? ""
            switch step.prefix(while: { $0 != ":" }) {
            case "movie": nav.open(.movie(value))
            case "show": nav.open(.show(value))
            case "album": if let a = app.albums.first { nav.open(.album(a.id)) }
            case "play": if let a = app.albums.first(where: { $0.title == value }) ?? app.albums.first { music.play(a.tracks) }
            case "now": nav.nowPlaying = true
            case "video": nav.video = VideoRequest(id: value)
            case "find": nav.query = value
            case "pair": let problem = await app.pair(with: value) { print("code", $0) }; print("paired", problem ?? "ok")
            default: if let s = Section(rawValue: step) { nav.section = s }
            }
        }
    }
}
#endif

/// Narrow (iPhone, the Duo's outer screen, half a screen): one column with a floating tab bar.
/// Wide (the Duo's inner screen, iPad): icon bar, page, and whatever you opened beside it.
struct MainLayout: View {
    @Environment(\.horizontalSizeClass) private var width
    @Environment(MusicPlayer.self) private var music
    @Environment(Nav.self) private var nav
    @State private var bars: CGFloat = 0

    var body: some View {
        if width == .regular { wide } else {
            GeometryReader { g in
                // The Duo's outer screen keeps a strip beside the page for the clock and camera. The rest of it holds the tabs.
                let e = g.safeAreaInsets
                narrow(side: e.trailing > 50 && e.leading < 20 ? .trailing : e.leading > 50 && e.trailing < 20 ? .leading : nil, strip: max(e.leading, e.trailing))
            }
        }
    }

    private func narrow(side: HorizontalAlignment?, strip: CGFloat) -> some View {
        @Bindable var nav = nav
        return NavigationStack(path: $nav.path) {
            // A navigation stack doesn't pass on the space its bars take, so each page is told.
            page.safeAreaPadding(.bottom, bars).background(Color.bg.ignoresSafeArea()).toolbarVisibility(.hidden, for: .navigationBar)
                .navigationDestination(for: Route.self) { r in
                    RoutePage(route: r).safeAreaPadding(.bottom, bars).background(Color.bg.ignoresSafeArea()).toolbarBackground(.hidden, for: .navigationBar)
                }
        }
        .overlay(alignment: .bottom) {
            VStack(spacing: 8) {
                if music.current != nil { MiniPlayer() }
                if side == nil { Dock() }
            }.padding(.horizontal, 12).padding(.bottom, 4)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { bars = $0 }
        }
        .overlay(alignment: side == .leading ? .bottomLeading : .bottomTrailing) {
            if let side { SideDock().frame(width: strip).offset(x: side == .leading ? -strip : strip).padding(.bottom, 10) }
        }
        // The keyboard covers the bars instead of pushing them up over the page.
        .ignoresSafeArea(.keyboard, edges: .bottom)
    }

    private var wide: some View {
        HStack(spacing: 0) {
            Rail()
            TwoPanes(showSecond: nav.path.last != nil) {
                page
            } second: {
                if let r = nav.path.last {
                    RoutePage(route: r)
                        .id(r)
                        .safeAreaInset(edge: .top) {
                            HStack {
                                Button { nav.path.removeLast() } label: { Image(systemName: nav.path.count > 1 ? "chevron.left" : "xmark") }
                                    .buttonStyle(Pill()).accessibilityLabel(nav.path.count > 1 ? "Back" : "Close")
                                Spacer()
                            }.padding(.horizontal, 16).padding(.top, 8)
                        }
                        .background(Color.card.opacity(0.55), in: .rect(cornerRadius: 28))
                        .clipShape(.rect(cornerRadius: 28))
                        .padding(8)
                }
            }
            .safeAreaInset(edge: .bottom, spacing: 0) { if music.current != nil { MiniPlayer().padding(.horizontal, 12).padding(.bottom, 8) } }
        }
    }

    @ViewBuilder private var page: some View {
        switch nav.section {
        case .home: HomePage()
        case .discover: DiscoverPage()
        case .music: MusicPage()
        case .movies: MoviesPage()
        case .tv: ShowsPage()
        case .search: SearchPage()
        case .settings: SettingsPage()
        }
    }
}

struct RoutePage: View {
    let route: Route
    var body: some View {
        switch route {
        case .movie(let id): MoviePage(id: id)
        case .show(let id): ShowPage(id: id)
        case .album(let id): AlbumPage(id: id)
        case .artist(let id): ArtistPage(id: id)
        case .downloads: DownloadsPage()
        }
    }
}

/// A page, and what you opened from it. Side by side with the gap on the Duo's fold; where that's too narrow, the second
/// covers the first. The first stays the same view throughout, so the library doesn't scroll back to the top.
struct TwoPanes<A: View, B: View>: View {
    let showSecond: Bool
    @ViewBuilder let first: A
    @ViewBuilder let second: B

    var body: some View {
        GeometryReader { g in
            let beside = showSecond && (g.size.width > g.size.height || g.size.width >= 640)
            let split = beside ? fold(g) : 0...0
            ZStack(alignment: .topLeading) {
                first
                    .frame(width: beside ? split.lowerBound : g.size.width)
                    .opacity(showSecond && !beside ? 0 : 1).allowsHitTesting(!showSecond || beside).accessibilityHidden(showSecond && !beside)
                if showSecond { second.frame(width: g.size.width - split.upperBound).padding(.leading, split.upperBound) }
            }
        }
    }

    /// Where the two sides meet: at an upright fold, or in the middle.
    private func fold(_ g: GeometryProxy) -> ClosedRange<CGFloat> {
        if #available(iOS 27.1, *), let f = g.reservedRegions(kind: .division, options: .includeInactive).map(\.frame).first(where: { $0.height > $0.width && $0.minX > 200 && $0.maxX < g.size.width - 200 }) {
            return f.minX...f.maxX
        }
        return g.size.width / 2...g.size.width / 2
    }
}

// MARK: Bars

struct Dock: View {
    @Environment(Nav.self) private var nav
    var body: some View {
        HStack(spacing: 0) {
            ForEach(Section.narrow) { s in SectionButton(section: s).frame(maxWidth: .infinity) }
        }
        .padding(.vertical, 8).padding(.horizontal, 6)
        .background(.regularMaterial, in: .rect(cornerRadius: 28))
        .shadow(color: .black.opacity(0.18), radius: 14, y: 5)
        .dynamicTypeSize(...DynamicTypeSize.large)
    }
}

/// The tabs, stacked in the strip beside the Duo's outer screen.
struct SideDock: View {
    var body: some View {
        VStack(spacing: 10) { ForEach(Section.narrow) { SectionButton(section: $0) } }
            .dynamicTypeSize(...DynamicTypeSize.large)
    }
}

struct Rail: View {
    var body: some View {
        VStack(spacing: 16) {
            ForEach(Section.allCases.dropLast(2)) { SectionButton(section: $0) }
            Spacer(minLength: 0)
            ForEach(Section.allCases.suffix(2)) { SectionButton(section: $0) }
        }
        .padding(.vertical, 16).frame(width: 76)
        .background(Color.card, in: .rect(cornerRadius: 26))
        .padding(.leading, 10).padding(.vertical, 8)
        .dynamicTypeSize(...DynamicTypeSize.large)
    }
}

struct SectionButton: View {
    let section: Section
    @Environment(Nav.self) private var nav
    var body: some View {
        let on = nav.section == section
        Button {
            if on { nav.path = [] } else { nav.section = section }
        } label: {
            VStack(spacing: 4) {
                Image(systemName: section.icon).font(.system(size: 17, weight: .semibold)).frame(width: 46, height: 32)
                    .foregroundStyle(on ? Color.bg : Color.muted).background(on ? Color.fg : .clear, in: .capsule)
                Text(section.rawValue).font(.ui(11, .semibold)).foregroundStyle(on ? Color.fg : Color.muted).lineLimit(1).fixedSize()
            }.contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

struct MiniPlayer: View {
    @Environment(MusicPlayer.self) private var music
    @Environment(Nav.self) private var nav
    @Environment(\.accent) private var accent

    var body: some View {
        if let t = music.current {
            HStack(spacing: 4) {
                Button { nav.nowPlaying = true } label: {
                    HStack(spacing: 12) {
                        Art(path: t.art, title: "").frame(width: 46, height: 46).clipShape(.rect(cornerRadius: 12))
                        VStack(alignment: .leading, spacing: 1) {
                            Text(t.title).font(.ui(15, .bold)).lineLimit(1)
                            if let under = music.problem ?? t.artist { Text(under).font(.ui(13)).lineLimit(1) }
                        }
                        Spacer(minLength: 0)
                    }.contentShape(.rect)
                }.accessibilityLabel("Open Now Playing, \(t.title)")
                Button { music.toggle() } label: { Image(systemName: music.playing ? "pause.fill" : "play.fill").frame(width: 44, height: 44) }.accessibilityLabel(music.playing ? "Pause" : "Play")
                Button { music.skip(1) } label: { Image(systemName: "forward.end.fill").frame(width: 44, height: 44) }.accessibilityLabel("Next song")
            }
            .font(.system(size: 19)).buttonStyle(.plain).foregroundStyle(accent.on)
            .padding(8)
            .background(alignment: .bottomLeading) {
                GeometryReader { g in
                    accent.on.opacity(0.85).frame(width: g.size.width * (music.duration > 0 ? min(1, music.time / music.duration) : 0), height: 3).frame(maxHeight: .infinity, alignment: .bottom)
                }
            }
            .background(accent.fill).clipShape(.rect(cornerRadius: 22))
            .dynamicTypeSize(...DynamicTypeSize.xLarge)
        }
    }
}

// MARK: Pieces

struct Pill: ButtonStyle {
    enum Kind { case plain, accent, on }
    var kind = Kind.plain
    @Environment(\.accent) private var accent
    init(_ kind: Kind = .plain) { self.kind = kind }

    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.ui(15, .semibold)).lineLimit(1)
            .padding(.horizontal, 18).frame(minWidth: 44, minHeight: 44)
            .foregroundStyle(kind == .accent ? accent.on : kind == .on ? Color.bg : Color.fg)
            .background(kind == .accent ? accent.fill : kind == .on ? Color.fg : Color.card, in: .capsule)
            .opacity(configuration.isPressed ? 0.7 : 1)
            .contentShape(.capsule)
    }
}

/// A picture from the PC, with the title behind it until it loads (or if there isn't one).
struct Art: View {
    let path: String?
    let title: String
    @Environment(AppModel.self) private var app
    @State private var image: UIImage?

    var body: some View {
        Color.art
            .overlay { if image == nil { Text(title).font(.ui(13, .semibold)).foregroundStyle(Color.muted).multilineTextAlignment(.center).padding(8) } }
            .overlay { if let image { Image(uiImage: image).resizable().scaledToFill() } }
            .clipped()
            .accessibilityHidden(true)
            .task(id: path) {
                guard let path, let url = app.downloads.extra(path) ?? app.url(path) else { image = nil; return }
                image = Pictures.cached(url)
                if image == nil { image = await Pictures.load(url) }
            }
    }
}

enum Pictures {
    nonisolated(unsafe) private static let cache: NSCache<NSURL, UIImage> = { let c = NSCache<NSURL, UIImage>(); c.totalCostLimit = 120 << 20; return c }()
    static func cached(_ url: URL) -> UIImage? { cache.object(forKey: url as NSURL) }

    /// Decoded away from the main thread and no larger than a big cover needs.
    nonisolated static func load(_ url: URL) async -> UIImage? {
        guard let (data, r) = try? await URLSession.shared.data(from: url), (r as? HTTPURLResponse)?.statusCode ?? 200 == 200 else { return nil }
        guard let src = CGImageSourceCreateWithData(data as CFData, nil),
              let cg = CGImageSourceCreateThumbnailAtIndex(src, 0, [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceThumbnailMaxPixelSize: 1200, kCGImageSourceShouldCacheImmediately: true] as CFDictionary) else { return nil }
        let image = UIImage(cgImage: cg)
        cache.setObject(image, forKey: url as NSURL, cost: cg.bytesPerRow * cg.height)
        return image
    }
}
