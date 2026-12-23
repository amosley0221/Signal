import AVFoundation
import MediaPlayer
import Observation
import SwiftUI
import UIKit

/// Music: the queue, playback in the background, the lock screen, and lyrics.
@MainActor @Observable
final class MusicPlayer {
    private(set) var queue: [Track] = []
    private(set) var index = 0
    private(set) var playing = false
    private(set) var time = 0.0
    private(set) var duration = 0.0
    private(set) var lyrics: Lyrics?
    private(set) var problem: String?
    /// The cover's main colour, behind Now Playing.
    private(set) var tint = Color(hue: 0.68, saturation: 0.35, brightness: 0.32)

    var current: Track? { queue.indices.contains(index) ? queue[index] : nil }
    var upNext: [(offset: Int, track: Track)] { queue.indices.dropFirst(index + 1).prefix(200).map { ($0, queue[$0]) } }

    @ObservationIgnored private let app: AppModel
    @ObservationIgnored private let player = AVPlayer()
    @ObservationIgnored private var itemStatus: NSKeyValueObservation?
    @ObservationIgnored private var rate: NSKeyValueObservation?
    @ObservationIgnored private var triedCopy = false
    @ObservationIgnored private var copy: URL?

    init(app: AppModel) {
        self.app = app
        player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 5), queue: .main) { [weak self] t in
            MainActor.assumeIsolated { self?.tick(t.seconds) }
        }
        rate = player.observe(\.timeControlStatus) { [weak self] p, _ in
            let on = p.timeControlStatus != .paused
            Task { @MainActor in self?.playing = on; self?.publish() }
        }
        let center = NotificationCenter.default
        center.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: nil, queue: .main) { [weak self] n in
            let item = n.object as? AVPlayerItem
            MainActor.assumeIsolated { if let self, item === self.player.currentItem { self.skip(1, following: true) } }
        }
        center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in
            let ended = n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt == AVAudioSession.InterruptionType.ended.rawValue
            let resume = AVAudioSession.InterruptionOptions(rawValue: n.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0).contains(.shouldResume)
            MainActor.assumeIsolated { if ended, resume, self?.current != nil { self?.player.play() } }
        }
        remote()
    }

    func play(_ tracks: [Track], at i: Int = 0, shuffled: Bool = false) {
        // Without the PC, only what's on this device.
        let here = app.offline ? tracks.filter { app.downloads.has($0.id) } : tracks
        guard !here.isEmpty, tracks.indices.contains(i) else { return }
        queue = shuffled ? here.shuffled() : here
        index = shuffled ? 0 : here.firstIndex(of: tracks[i]) ?? 0
        start()
    }

    func jump(to i: Int) { guard queue.indices.contains(i) else { return }; index = i; start() }

    func toggle() { player.timeControlStatus == .paused ? player.play() : player.pause() }
    func pause() { player.pause() }

    func skip(_ d: Int, following: Bool = false) {
        if d < 0, time > 4 { seek(0); return }
        guard queue.indices.contains(index + d) else { if d > 0 { player.pause() } else { seek(0) }; return }
        index += d
        start(following: following)
    }

    func seek(_ s: Double) {
        time = s
        player.seek(to: CMTime(seconds: s, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] _ in
            Task { @MainActor in self?.publish() }
        }
    }

    func stop() {
        player.replaceCurrentItem(with: nil)
        queue = []; index = 0; lyrics = nil
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    }

    private func start(following: Bool = false) {
        guard let t = current, let url = app.downloads.file(t.id) ?? app.url("/api/stream/\(t.id)") else { return }
        // Setting up sound can hold up the screen, so not again when one song simply follows another.
        if !following {
            try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default, policy: .longFormAudio)
            try? AVAudioSession.sharedInstance().setActive(true)
        }
        triedCopy = false; problem = nil; time = 0; duration = t.seconds; lyrics = nil
        if let copy { try? FileManager.default.removeItem(at: copy); self.copy = nil }
        load(url)
        publish()
        Task {
            let path = "/api/lyrics/\(t.id)"
            let kept = app.downloads.extra(path).flatMap { try? JSONDecoder().decode(Lyrics.self, from: Data(contentsOf: $0)) }
            let l = if let kept { Lyrics?.some(kept) } else { try? await app.get(Lyrics.self, path) }
            if current?.id == t.id, l?.lines.isEmpty == false { lyrics = l }
        }
        Task { await loadArt(t) }
    }

    private func load(_ url: URL) {
        let item = AVPlayerItem(url: url)
        itemStatus = item.observe(\.status) { [weak self] i, _ in
            let failed = i.status == .failed
            Task { @MainActor in if failed, self?.player.currentItem === i { await self?.useCopy() } }
        }
        player.replaceCurrentItem(with: item)
        player.play()
    }

    /// A format Apple can't play (Ogg, APE…): the PC makes a FLAC copy instead.
    private func useCopy() async {
        guard let t = current else { return }
        guard !triedCopy, let url = app.url("/api/download/\(t.id)?quality=apple") else { problem = "Couldn't play \(t.title)"; return }
        triedCopy = true
        do {
            let (file, r) = try await URLSession.shared.download(from: url)
            guard (r as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
            let to = FileManager.default.temporaryDirectory.appending(path: "\(UUID().uuidString).flac")
            try FileManager.default.moveItem(at: file, to: to)
            guard current?.id == t.id else { try? FileManager.default.removeItem(at: to); return }
            copy = to
            load(to)
        } catch {
            if current?.id == t.id { problem = "Couldn't play \(t.title)" }
        }
    }

    private func tick(_ s: Double) {
        guard s.isFinite else { return }
        time = s
        if let d = player.currentItem?.duration.seconds, d.isFinite, d > 0 { duration = d }
    }

    // MARK: Lock screen and Control Centre

    @ObservationIgnored private var artwork: (id: String, art: MPMediaItemArtwork)?

    private func publish() {
        guard let t = current else { return }
        var i: [String: Any] = [
            MPMediaItemPropertyTitle: t.title, MPMediaItemPropertyArtist: t.artist ?? "", MPMediaItemPropertyAlbumTitle: t.album ?? "",
            MPMediaItemPropertyPlaybackDuration: duration, MPNowPlayingInfoPropertyElapsedPlaybackTime: time,
            MPNowPlayingInfoPropertyPlaybackRate: playing ? 1.0 : 0.0,
        ]
        if let artwork, artwork.id == t.id { i[MPMediaItemPropertyArtwork] = artwork.art }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = i
    }

    private func remote() {
        let c = MPRemoteCommandCenter.shared()
        func on(_ command: MPRemoteCommand, _ act: @escaping @MainActor (MusicPlayer, MPRemoteCommandEvent) -> Void) {
            command.addTarget { [weak self] e in
                MainActor.assumeIsolated {
                    guard let self, self.current != nil else { return .noActionableNowPlayingItem }
                    act(self, e)
                    return .success
                }
            }
        }
        on(c.playCommand) { p, _ in p.player.play() }
        on(c.pauseCommand) { p, _ in p.player.pause() }
        on(c.togglePlayPauseCommand) { p, _ in p.toggle() }
        on(c.nextTrackCommand) { p, _ in p.skip(1) }
        on(c.previousTrackCommand) { p, _ in p.skip(-1) }
        on(c.changePlaybackPositionCommand) { p, e in if let e = e as? MPChangePlaybackPositionCommandEvent { p.seek(e.positionTime) } }
    }

    private func loadArt(_ t: Track) async {
        guard let path = t.art, let url = app.downloads.extra(path) ?? app.url(path), let (d, _) = try? await URLSession.shared.data(from: url) else { return }
        // Reading the picture takes a moment; do it away from the screen's work.
        let (image, color) = await Task.detached { let i = UIImage(data: d); return (i, i?.mainColor) }.value
        guard let image, current?.id == t.id else { return }
        artwork = (t.id, Self.artwork(image))
        if let c = color { withAnimation(.easeInOut(duration: 0.6)) { tint = c } }
        publish()
    }

    /// Made outside the main actor: the system asks for the picture from its own thread.
    private nonisolated static func artwork(_ image: UIImage) -> MPMediaItemArtwork {
        MPMediaItemArtwork(boundsSize: image.size) { _ in image }
    }
}

extension UIImage {
    /// The strongest hue in the picture, darkened so white text reads on it.
    nonisolated var mainColor: Color? {
        let n = 24
        var px = [UInt8](repeating: 0, count: n * n * 4)
        guard let cg = cgImage, let c = CGContext(data: &px, width: n, height: n, bitsPerComponent: 8, bytesPerRow: n * 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        c.draw(cg, in: CGRect(x: 0, y: 0, width: n, height: n))
        var bins = [Double](repeating: 0, count: 24)
        var sat = 0.0
        for i in stride(from: 0, to: px.count, by: 4) {
            var h: CGFloat = 0, s: CGFloat = 0, b: CGFloat = 0
            UIColor(red: CGFloat(px[i]) / 255, green: CGFloat(px[i + 1]) / 255, blue: CGFloat(px[i + 2]) / 255, alpha: 1).getHue(&h, saturation: &s, brightness: &b, alpha: nil)
            guard b > 0.12, s > 0.08 else { continue }
            bins[min(23, Int(h * 24))] += Double(s * b)
            sat += Double(s)
        }
        guard let top = bins.max(), top > 0, let i = bins.firstIndex(of: top) else { return nil }
        return Color(hue: (Double(i) + 0.5) / 24, saturation: min(0.7, sat / Double(n * n) * 1.2), brightness: 0.36)
    }
}
