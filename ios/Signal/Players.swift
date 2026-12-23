import AVKit
import SwiftUI

// MARK: Now Playing

/// Lyrics first, on a background from the cover. One column when narrow; cover beside lyrics when wide.
/// Partly folded, the system puts the two halves on either side of the fold.
struct NowPlayingView: View {
    @Environment(MusicPlayer.self) private var music
    @Environment(\.dismiss) private var dismiss
    @Environment(\.horizontalSizeClass) private var width
    @State private var showQueue = false

    var body: some View {
        ZStack {
            LinearGradient(colors: [music.tint, .black], startPoint: .top, endPoint: .bottom).ignoresSafeArea()
            if let t = music.current {
                if width == .regular {
                    if #available(iOS 27.1, *) {
                        ArrangementView { words(t).padding(.leading, 16) } secondary: { side(t) }.arrangementViewStyle(.split)
                    } else {
                        HStack(spacing: 0) { side(t).frame(maxWidth: 420); words(t) }
                    }
                } else {
                    VStack(spacing: 14) { header(t); if hasMiddle { words(t) } else { Spacer(); cover(t); Spacer() }; controls(t) }.padding(.horizontal, 18).padding(.vertical, 12)
                }
            }
        }
        .foregroundStyle(.white).environment(\.colorScheme, .dark)
        .onChange(of: music.current == nil) { _, gone in if gone { dismiss() } }
    }

    private var hasMiddle: Bool { showQueue || music.lyrics != nil }

    private func side(_ t: Track) -> some View {
        VStack(spacing: 18) { header(t); Spacer(minLength: 0); cover(t); Spacer(minLength: 0); controls(t) }.padding(20)
    }

    private func header(_ t: Track) -> some View {
        HStack(spacing: 12) {
            Button { dismiss() } label: { Image(systemName: "chevron.down").font(.system(size: 17, weight: .bold)).frame(width: 44, height: 44).background(.white.opacity(0.15), in: .circle) }.accessibilityLabel("Close Now Playing")
            VStack(alignment: .leading, spacing: 1) {
                Text(t.title).font(.ui(18, .bold)).lineLimit(1)
                Text(music.problem ?? [t.artist, t.album].compactMap { $0 }.joined(separator: " · ")).font(.ui(14)).opacity(0.75).lineLimit(1)
            }
            Spacer(minLength: 0)
            DownloadButton(items: [Download(t)], small: true).id(t.id).environment(\.colorScheme, .dark)
        }.buttonStyle(.plain)
    }

    private func cover(_ t: Track) -> some View {
        Art(path: t.art, title: t.album ?? t.title).aspectRatio(1, contentMode: .fit).clipShape(.rect(cornerRadius: 28)).frame(maxWidth: 380).shadow(color: .black.opacity(0.35), radius: 24, y: 12)
    }

    @ViewBuilder private func words(_ t: Track) -> some View {
        if showQueue { QueueView() } else if let l = music.lyrics { LyricsView(lyrics: l).id(t.id) } else {
            Text("No lyrics for this song").font(.ui(20, .semibold)).opacity(0.6).frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    private func controls(_ t: Track) -> some View {
        VStack(spacing: 10) {
            Seek()
            HStack { Text(clock(music.time)); Spacer(); Text(t.quality).lineLimit(1); Spacer(); Text("-" + clock(music.duration - music.time)) }.font(.ui(13)).monospacedDigit().opacity(0.75)
            HStack {
                Button { withAnimation { showQueue.toggle() } } label: { Image(systemName: showQueue ? "quote.bubble.fill" : "list.bullet").frame(width: 44, height: 44) }.accessibilityLabel(showQueue ? "Lyrics" : "Up next")
                Spacer()
                Button { music.skip(-1) } label: { Image(systemName: "backward.end.fill").frame(width: 50, height: 50) }.accessibilityLabel("Previous")
                PlayPause()
                Button { music.skip(1) } label: { Image(systemName: "forward.end.fill").frame(width: 50, height: 50) }.accessibilityLabel("Next")
                Spacer()
                RoutePicker().frame(width: 44, height: 44).accessibilityLabel("AirPlay")
            }.font(.system(size: 20, weight: .semibold))
        }
        .buttonStyle(.plain).padding(16).background(.white.opacity(0.13), in: .rect(cornerRadius: 28)).dynamicTypeSize(...DynamicTypeSize.xLarge)
    }
}

private struct PlayPause: View {
    @Environment(MusicPlayer.self) private var music
    @Environment(\.accent) private var accent
    var body: some View {
        Button { music.toggle() } label: { Image(systemName: music.playing ? "pause.fill" : "play.fill").font(.system(size: 24)).foregroundStyle(accent.on).frame(width: 62, height: 62).background(accent.fill, in: .circle) }.accessibilityLabel(music.playing ? "Pause" : "Play")
    }
}

private struct Seek: View {
    @Environment(MusicPlayer.self) private var music
    @Environment(\.accent) private var accent
    @State private var drag: Double?
    var body: some View {
        Slider(value: Binding { drag ?? min(music.time, max(1, music.duration)) } set: { drag = $0 }, in: 0...max(1, music.duration)) { editing in
            if !editing, let d = drag { music.seek(d); drag = nil }
        }.tint(accent.fill).accessibilityLabel("Position")
    }
}

private struct LyricsView: View {
    let lyrics: Lyrics
    @Environment(MusicPlayer.self) private var music

    var body: some View {
        let synced = lyrics.synced != false
        let on = synced ? lyrics.lines.lastIndex { $0.t <= music.time + 0.2 } : nil
        let english = Dictionary((lyrics.translation ?? []).map { ($0.t, $0.text) }) { a, _ in a }
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 20) {
                    ForEach(Array(lyrics.lines.enumerated()), id: \.offset) { i, l in
                        Button { if synced { music.seek(l.t) } } label: {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(l.text.isEmpty ? "♪" : l.text).font(.ui(28, .bold, relativeTo: .title)).kerning(-0.6)
                                if let e = english[l.t] { Text(e).font(.ui(16)) }
                            }.multilineTextAlignment(.leading).opacity(!synced || i == on ? 1 : 0.45).frame(maxWidth: .infinity, alignment: .leading).contentShape(.rect)
                        }.buttonStyle(.plain).id(i)
                    }
                }.padding(.vertical, 140).padding(.horizontal, 10)
            }
            .scrollIndicators(.hidden)
            .mask { LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black, location: 0.1), .init(color: .black, location: 0.9), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom) }
            .onAppear { proxy.scrollTo(on ?? 0, anchor: .center) }
            .onChange(of: on) { _, i in withAnimation(.easeInOut(duration: 0.35)) { proxy.scrollTo(i ?? 0, anchor: .center) } }
        }
    }
}

private struct QueueView: View {
    @Environment(MusicPlayer.self) private var music
    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 12) {
                Text(music.upNext.isEmpty ? "Nothing up next" : "Up next").font(.ui(22, .bold))
                ForEach(music.upNext, id: \.offset) { i, t in
                    Button { music.jump(to: i) } label: {
                        HStack(spacing: 12) {
                            Art(path: t.art, title: "").frame(width: 46, height: 46).clipShape(.rect(cornerRadius: 10))
                            VStack(alignment: .leading) { Text(t.title).font(.ui(16, .semibold)).lineLimit(1); Text(t.artist ?? "").font(.ui(13)).opacity(0.7).lineLimit(1) }
                            Spacer(minLength: 0)
                        }.contentShape(.rect)
                    }.buttonStyle(.plain)
                }
            }.padding(.vertical, 24).padding(.horizontal, 10)
        }.scrollIndicators(.hidden)
    }
}

private struct RoutePicker: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView { let v = AVRoutePickerView(); v.tintColor = .white; v.activeTintColor = .white; return v }
    func updateUIView(_ v: AVRoutePickerView, context: Context) {}
}

// MARK: Video

/// Plays the file as it is when Apple can, otherwise the version the PC converts as you watch.
@MainActor @Observable
final class VideoModel {
    let player = AVPlayer()
    private(set) var title = ""
    private(set) var message: String? = "Loading…"
    private(set) var info = PlayInfo()
    private(set) var subtitles: [Subtitle] = []
    private(set) var quality: String?
    private(set) var audio = 0
    private(set) var subtitle: Subtitle?
    private(set) var cue: String?
    private(set) var next: Episode?
    var finished = false

    @ObservationIgnored private let app: AppModel
    @ObservationIgnored private var id: String
    /// The downloaded file, if there is one.
    @ObservationIgnored private var local: URL?
    @ObservationIgnored private var length = 0.0
    @ObservationIgnored private var cues: [Cue] = []
    @ObservationIgnored private var watchers: [Any] = []
    @ObservationIgnored private var status: NSKeyValueObservation?
    @ObservationIgnored private var reported = Date.distantPast
    @ObservationIgnored private var tracksProgress = true

    init(app: AppModel, id: String) { self.app = app; self.id = id }

    func open(fromStart: Bool) async {
        var start = 0.0, container = ""
        // Without the PC, another copy of the same movie that's on this device will do.
        if app.offline, !app.downloads.has(id), let m = app.movie(id), let c = app.entry(id)?.all.first(where: { app.downloads.has($0.id) && m.sharesPlace(with: $0) }) { id = c.id }
        local = app.downloads.file(id)
        if let m = app.movie(id) {
            title = m.title; length = (m.durationMs ?? 0) / 1000; start = m.started ? m.viewOffsetMs! / 1000 : 0; container = m.container ?? ""; subtitles = m.subtitles ?? []
        } else if let s = app.catalog.shows.first(where: { $0.episodes.contains { $0.id == id } }), let i = s.episodes.firstIndex(where: { $0.id == id }) {
            let e = s.episodes[i]
            title = "\(s.title) · S\(e.season) E\(e.episode)"; length = (e.durationMs ?? 0) / 1000; start = e.started ? e.viewOffsetMs! / 1000 : 0; container = e.container ?? ""; subtitles = e.subtitles ?? []
            next = s.episodes.dropFirst(i + 1).first { !app.missing([$0.id]) }
        } else if let v = app.catalog.videos.first(where: { $0.id == id }) {
            title = v.title; length = (v.durationMs ?? 0) / 1000; container = v.container ?? ""; tracksProgress = false
        }
        else if let d = app.downloads.items[id] { title = d.title }
        if fromStart { start = 0 }
        if app.missing([id]) { message = "This isn't downloaded, and \(app.pcName) can't be reached."; return }
        message = local == nil ? "Loading from \(app.pcName)…" : "Loading…"
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
        try? AVAudioSession.sharedInstance().setActive(true)
        player.allowsExternalPlayback = true
        watchers.append(player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 4), queue: .main) { [weak self] t in MainActor.assumeIsolated { self?.tick(t.seconds) } })
        watchers.append(NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: nil, queue: .main) { [weak self] n in
            let item = n.object as? AVPlayerItem
            MainActor.assumeIsolated { if let self, item === self.player.currentItem { self.report(done: true); self.finished = true } }
        })
        if local != nil { play(nil, from: start); return }
        info = (try? await app.get(PlayInfo.self, "/api/play/\(id)", timeout: 60)) ?? PlayInfo()
        guard !Task.isCancelled else { return }
        subtitles += info.subtitles ?? []
        audio = info.audio?.first { $0.default == true }?.index ?? 0
        // iPhones also play HEVC and Dolby sound in these files; if one turns out not to work, `failed` converts it.
        let native = info.webSafe == true || ["MP4", "M4V", "MOV"].contains(container.uppercased())
        play(native || !info.canConvert ? nil : info.qualities?.first?.id, from: start)
    }

    private func play(_ q: String?, from: Double) {
        quality = q
        let path = q.map { "/api/hls/\(id)/index.m3u8?q=\($0)&a=\(audio)&start=\(Int(from))" } ?? "/api/stream/\(id)"
        guard let url = local ?? app.url(path) else { return }
        let item = AVPlayerItem(url: url)
        status = item.observe(\.status) { [weak self] i, _ in
            let s = i.status
            Task { @MainActor in
                guard let self, self.player.currentItem === i else { return }
                if s == .readyToPlay { self.message = nil } else if s == .failed { self.failed(from: from) }
            }
        }
        player.replaceCurrentItem(with: item)
        if from > 0 { player.seek(to: CMTime(seconds: from, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: CMTime(value: 1, timescale: 1)) }
        player.play()
    }

    private func failed(from: Double) {
        if local != nil { message = "This download doesn't play. Remove it and download it again."; return }
        if quality == nil, info.canConvert, let q = info.qualities?.first?.id { message = "Converting on \(app.pcName)…"; play(q, from: from) } else {
            message = info.canConvert ? "\(app.pcName) couldn't convert this video." : "This video can't play here, and \(app.pcName) can't convert it."
        }
    }

    private var now: Double { let t = player.currentTime().seconds; return t.isFinite ? t : 0 }

    func choose(quality q: String?) { message = "Loading from \(app.pcName)…"; play(q, from: now) }
    func choose(audio a: Int) { audio = a; message = "Loading from \(app.pcName)…"; play(quality ?? info.qualities?.first?.id, from: now) }

    func choose(subtitle s: Subtitle?) async {
        subtitle = s; cues = []; cue = nil
        guard let s else { return }
        // Subtitles inside a big file take the PC a while to pull out the first time.
        let kept = app.downloads.extra(s.url).flatMap { try? Data(contentsOf: $0) }
        let data = if let kept { Data?.some(kept) } else { try? await app.request(s.url, timeout: 600) }
        guard subtitle == s else { return }
        cues = Cue.parse(data.map { String(decoding: $0, as: UTF8.self) } ?? "")
        if cues.isEmpty { subtitle = nil; cue = "Couldn't load those subtitles"; try? await Task.sleep(for: .seconds(3)); cue = nil }
    }

    private func tick(_ s: Double) {
        if !cues.isEmpty { let c = cues.last { $0.start <= s && s < $0.end }?.text; if c != cue { cue = c } }
        if player.timeControlStatus == .playing, Date().timeIntervalSince(reported) > 15 { report() }
    }

    func report(done: Bool = false) {
        let p = now
        guard tracksProgress, done || p >= 5 else { return }
        let total = length > 0 ? length : player.currentItem?.duration.seconds ?? 0
        reported = .now
        let watched = done || (total.isFinite && total > 0 && p >= total * 0.92)
        app.saveProgress(id, positionMs: (watched ? total : p) * 1000, watched: watched)
    }

    func close() {
        if !finished { report() }
        player.replaceCurrentItem(with: nil)
        status = nil
        if let t = watchers.first { player.removeTimeObserver(t) }
        watchers.dropFirst().forEach(NotificationCenter.default.removeObserver)
        watchers = []
    }

    struct Cue {
        let start: Double, end: Double, text: String

        /// SRT and WebVTT differ only in details that don't matter here.
        static func parse(_ s: String) -> [Cue] {
            s.replacingOccurrences(of: "\r", with: "").components(separatedBy: "\n\n").compactMap { block in
                let lines = block.components(separatedBy: "\n")
                guard let i = lines.firstIndex(where: { $0.contains("-->") }) else { return nil }
                let ends = lines[i].components(separatedBy: "-->").map(seconds)
                let text = lines[(i + 1)...].joined(separator: "\n").replacing(/<[^>]+>|\{\\[^}]*\}/, with: "").trimmingCharacters(in: .whitespacesAndNewlines)
                guard ends.count == 2, let a = ends[0], let b = ends[1], !text.isEmpty else { return nil }
                return Cue(start: a, end: b, text: text)
            }
        }

        private static func seconds(_ s: String) -> Double? {
            guard let stamp = s.split(separator: " ").first else { return nil }
            let parts = stamp.replacingOccurrences(of: ",", with: ".").split(separator: ":").map { Double($0) }
            guard !parts.isEmpty, !parts.contains(nil) else { return nil }
            return parts.reduce(0) { $0 * 60 + $1! }
        }
    }
}

struct VideoScreen: View {
    let request: VideoRequest
    @Environment(AppModel.self) private var app
    @Environment(MusicPlayer.self) private var music
    @Environment(Nav.self) private var nav
    @State private var model: VideoModel?
    @State private var showBar = true
    @State private var touched = 0

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let model {
                VStack(spacing: 0) {
                    // Hidden, not removed: removing it would close its menu while you're choosing.
                    let shown = showBar || model.message != nil
                    bar(model).frame(height: shown ? nil : 0).clipped().opacity(shown ? 1 : 0).allowsHitTesting(shown).accessibilityHidden(!shown)
                    PlayerController(model: model).ignoresSafeArea(edges: [.horizontal, .bottom])
                }
                .simultaneousGesture(TapGesture().onEnded { withAnimation { showBar = true }; touched += 1 })
                .task(id: touched) {
                    try? await Task.sleep(for: .seconds(4))
                    if !Task.isCancelled, model.player.timeControlStatus == .playing { withAnimation { showBar = false } }
                }
                if let c = model.cue {
                    Text(c).font(.ui(20, .semibold)).multilineTextAlignment(.center).padding(.horizontal, 12).padding(.vertical, 6).background(.black.opacity(0.65), in: .rect(cornerRadius: 10))
                        .frame(maxHeight: .infinity, alignment: .bottom).padding(.bottom, 70).padding(.horizontal, 20).allowsHitTesting(false)
                }
                if let m = model.message { Text(m).font(.ui(16, .semibold)).multilineTextAlignment(.center).padding(30).allowsHitTesting(false) }
            }
        }
        .foregroundStyle(.white)
        .task {
            music.pause()
            let m = VideoModel(app: app, id: request.id)
            model = m
            await m.open(fromStart: request.fromStart)
        }
        .onChange(of: model?.finished) { _, done in
            guard done == true else { return }
            nav.video = model?.next.map { VideoRequest(id: $0.id) }
        }
        .onDisappear { model?.close() }
    }

    /// Close, and the choices the PC offers. Hides itself while the video plays; a tap brings it back.
    private func bar(_ m: VideoModel) -> some View {
        HStack(spacing: 10) {
            Button { nav.video = nil } label: { Image(systemName: "xmark").font(.system(size: 16, weight: .bold)).frame(width: 44, height: 44).background(.white.opacity(0.15), in: .circle) }.accessibilityLabel("Close")
            Text(m.title).font(.ui(16, .semibold)).lineLimit(1)
            Spacer(minLength: 0)
            if m.info.canConvert || !m.subtitles.isEmpty {
                Menu {
                    if m.info.canConvert, let q = m.info.qualities {
                        Picker("Quality", selection: Binding { m.quality } set: { m.choose(quality: $0) }) {
                            Text("Original").tag(String?.none)
                            ForEach(q, id: \.self) { Text($0.label).tag(String?.some($0.id)) }
                        }.pickerStyle(.menu)
                    }
                    if m.info.canConvert, let a = m.info.audio, a.count > 1 {
                        Picker("Sound", selection: Binding { m.audio } set: { m.choose(audio: $0) }) { ForEach(a, id: \.self) { Text($0.label).tag($0.index) } }.pickerStyle(.menu)
                    }
                    if !m.subtitles.isEmpty {
                        Picker("Subtitles", selection: Binding { m.subtitle } set: { s in Task { await m.choose(subtitle: s) } }) {
                            Text("Off").tag(Subtitle?.none)
                            ForEach(m.subtitles, id: \.self) { Text($0.label ?? $0.language ?? "Subtitles").tag(Subtitle?.some($0)) }
                        }.pickerStyle(.menu)
                    }
                } label: { Image(systemName: "slider.horizontal.3").font(.system(size: 17, weight: .bold)).frame(width: 44, height: 44).background(.white.opacity(0.15), in: .circle) }.accessibilityLabel("Quality, sound and subtitles")
            }
            if let n = m.next { Button { nav.video = VideoRequest(id: n.id) } label: { Image(systemName: "forward.end.fill").frame(width: 44, height: 44).background(.white.opacity(0.15), in: .circle) }.accessibilityLabel("Next episode") }
        }.buttonStyle(.plain).padding(.horizontal, 14).padding(.vertical, 6)
    }
}

/// Apple's own player, for its controls, AirPlay and Picture in Picture.
private struct PlayerController: UIViewControllerRepresentable {
    let model: VideoModel

    func makeUIViewController(context: Context) -> AVPlayerViewController {
        let c = AVPlayerViewController()
        c.player = model.player
        c.allowsPictureInPicturePlayback = true
        c.canStartPictureInPictureAutomaticallyFromInline = true
        return c
    }

    func updateUIViewController(_ c: AVPlayerViewController, context: Context) {}
}
