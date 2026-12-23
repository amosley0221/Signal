import SwiftUI

/// Discover: swipe through your own movies and shows you've never started, one card at a time.
struct DiscoverPage: View {
    @Environment(AppModel.self) private var app
    @Environment(Nav.self) private var nav
    @State private var picks: [Pick]?
    /// Kept in Nav, so opening or closing the phone stays on this card.
    private var at: String? { nav.card }

    var body: some View {
        GeometryReader { g in
            if let picks {
                ScrollView {
                    LazyVStack(spacing: 0) {
                        ForEach(picks) { p in
                            DiscoverCard(pick: p, wide: g.size.width > g.size.height) { notTonight(p) }
                                .padding(.horizontal, 10).padding(.vertical, 6).frame(width: g.size.width, height: g.size.height)
                        }
                        end(empty: picks.isEmpty).padding(.horizontal, 10).padding(.vertical, 6).frame(width: g.size.width, height: g.size.height).id("end")
                    }.scrollTargetLayout()
                }
                .scrollTargetBehavior(OneCard(height: g.size.height)).scrollPosition(id: Binding { nav.card } set: { if let id = $0 { nav.card = id } }).scrollIndicators(.hidden)
            }
        }
        .onAppear { if picks == nil { deal() } }
        // Started or finished one, or the PC has new titles: drop or add those, and stay on this card.
        .onChange(of: app.catalog.movies) { deal() }
        .onChange(of: app.catalog.shows) { deal() }
    }

    private func deal() {
        let now = Date().timeIntervalSince1970
        let all = Pick.all(movies: app.catalog.movies, shows: app.catalog.shows, skipped: app.skipped, seed: Int(now / 86_400) + nav.shuffles, now: now)
        // The card you're on stays, even if you've just started it.
        if let at, let old = picks, let i = old.firstIndex(where: { $0.id == at }), !all.contains(where: { $0.id == at }), app.skipped[at] == nil {
            picks = all.filter { p in !old[...i].contains { $0.id == p.id } }
            picks = old[...i].filter { o in o.id == at || all.contains { $0.id == o.id } } + picks!
        } else { picks = all }
    }

    /// Take this card out, so the next one moves up into its place. Scrolling there first and then taking it out would skip a card.
    private func notTonight(_ p: Pick) {
        guard let all = picks, let i = all.firstIndex(where: { $0.id == p.id }) else { return }
        app.skip(p.id)
        withAnimation(.snappy) {
            picks?.remove(at: i)
            nav.card = i + 1 < all.count ? all[i + 1].id : "end"
        }
    }

    private func end(empty: Bool) -> some View {
        let skipped = app.skipped.values.contains { Date().timeIntervalSince1970 - $0 < Pick.skipSeconds }
        let nothing = empty && !skipped
        return VStack(spacing: 10) {
            Text(nothing ? "Nothing waiting" : "That's everything").font(.ui(26, .bold, relativeTo: .title))
            Text(nothing ? "Movies and shows you haven't started will show up here." : "You've been through every movie and show you haven't started.").foregroundStyle(Color.muted).multilineTextAlignment(.center)
            if !nothing {
                Button(skipped ? "Bring back “Not tonight”" : "Shuffle again") {
                    app.skipped = [:]; nav.shuffles += 1; nav.card = nil; deal(); nav.card = picks?.first?.id
                }.buttonStyle(Pill(.accent)).padding(.top, 8)
            }
        }
        .padding(28).frame(maxWidth: .infinity, maxHeight: .infinity).background(Color.card, in: .rect(cornerRadius: 28))
    }
}

/// Each swipe turns exactly one card, however slow it is. The system's own paging slides back after a slow swipe that stops short of halfway.
private struct OneCard: ScrollTargetBehavior {
    let height: CGFloat
    func updateTarget(_ target: inout ScrollTarget, context: TargetContext) {
        guard height > 0 else { return }
        let from = (context.originalTarget.rect.minY / height).rounded(), moved = target.rect.minY - context.originalTarget.rect.minY
        target.rect.origin.y = (from + (abs(moved) > height * 0.1 ? (moved > 0 ? 1 : -1) : 0)) * height
    }
}

private struct DiscoverCard: View {
    let pick: Pick
    let wide: Bool
    let notTonight: () -> Void
    @Environment(AppModel.self) private var app
    @Environment(Nav.self) private var nav
    @Environment(\.openURL) private var openURL

    var body: some View {
        Art(path: wide ? pick.backdrop ?? pick.poster : pick.poster ?? pick.backdrop, title: "")
            .overlay { LinearGradient(stops: [.init(color: .clear, location: 0.3), .init(color: .black.opacity(0.6), location: 0.62), .init(color: .black.opacity(0.92), location: 1)], startPoint: .top, endPoint: .bottom) }
            .overlay(alignment: .bottom) {
                HStack(alignment: .bottom, spacing: 10) {
                    VStack(alignment: .leading, spacing: 12) {
                        Text(facts).font(.ui(13, .semibold)).lineLimit(2)
                        Text(pick.title).font(.ui(34, .bold, relativeTo: .largeTitle)).kerning(-1).lineLimit(3).minimumScaleFactor(0.6).accessibilityAddTraits(.isHeader)
                        if let s = pick.synopsis, !s.isEmpty { Text(s).font(.ui(14)).opacity(0.85).lineLimit(3) }
                        ViewThatFits(in: .horizontal) { HStack(spacing: 8) { buttons }; VStack(alignment: .leading, spacing: 8) { buttons } }.padding(.top, 6)
                    }.frame(maxWidth: 560, alignment: .leading)
                    Spacer(minLength: 0)
                    VStack(spacing: 14) {
                        let saved = app.isSaved(pick.id)
                        side(saved ? "bookmark.fill" : "bookmark", saved ? "Saved" : "Save", on: saved) { app.toggleSaved(pick.id) }
                        side("play.rectangle", "Trailer", action: trailer)
                        side("info", "Details") { switch pick { case .movie(let m): nav.open(.movie(m.id)); case .show(let s): nav.open(.show(s.id)) } }
                    }
                }.foregroundStyle(.white).padding(.leading, 20).padding(.trailing, 12).padding(.vertical, 20)
            }
            .clipShape(.rect(cornerRadius: 28))
            .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }

    @ViewBuilder private var buttons: some View {
        Button {
            switch pick { case .movie(let m): nav.video = VideoRequest(id: m.id); case .show(let s): if let e = s.episodes.first { nav.video = VideoRequest(id: e.id) } }
        } label: { Label("Play", systemImage: "play.fill") }.buttonStyle(Pill(.accent))
        Button("Not tonight", action: notTonight).buttonStyle(GlassPill())
    }

    private var facts: String {
        var out: [String?] = switch pick {
        case .movie(let m): ["Movie", m.year.map(String.init), m.durationMs.flatMap { $0 >= 60_000 ? minutes($0) : nil }, m.rating.map(stars), m.genres?.first]
        case .show(let s): ["Show", s.year.map(String.init), plural(s.seasons.count, "season"), s.rating.map(stars), s.genres?.first]
        }
        out.removeAll { $0 == nil }
        return out.compactMap { $0 }.joined(separator: " · ")
    }
    private func stars(_ r: Double) -> String { "★ " + r.formatted(.number.precision(.fractionLength(1))) }

    private func trailer() {
        var c = URLComponents(string: "https://www.youtube.com/results")!
        c.queryItems = [URLQueryItem(name: "search_query", value: [pick.title, pick.year.map(String.init), "trailer"].compactMap { $0 }.joined(separator: " "))]
        if let url = c.url { openURL(url) }
    }

    private func side(_ icon: String, _ label: String, on: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) { SideLabel(icon: icon, label: label, on: on) }.buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
    }
}

private struct SideLabel: View {
    let icon: String, label: String, on: Bool
    @Environment(\.accent) private var accent
    var body: some View {
        VStack(spacing: 4) {
            Image(systemName: icon).font(.system(size: 20, weight: .semibold)).foregroundStyle(on ? accent.on : .white).frame(width: 48, height: 48)
                .background { if on { Circle().fill(accent.fill) } else { Circle().fill(.white.opacity(0.2)) } }
            Text(label).font(.ui(12, .semibold)).lineLimit(1).fixedSize()
        }.frame(width: 60).contentShape(.rect).dynamicTypeSize(...DynamicTypeSize.large)
    }
}

/// A quiet button on top of a picture.
private struct GlassPill: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.ui(15, .semibold)).lineLimit(1).padding(.horizontal, 18).frame(minHeight: 44).foregroundStyle(.white)
            .background(.white.opacity(configuration.isPressed ? 0.35 : 0.2), in: .capsule).contentShape(.capsule)
    }
}

/// Save for later, on movie and show pages.
struct SaveButton: View {
    let id: String
    @Environment(AppModel.self) private var app
    var body: some View {
        let on = app.isSaved(id)
        Button { app.toggleSaved(id) } label: { Label(on ? "Saved" : "Save", systemImage: on ? "bookmark.fill" : "bookmark") }.buttonStyle(Pill(on ? .on : .plain))
    }
}
