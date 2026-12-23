import CryptoKit
import SwiftUI
import UIKit

/// One song or video kept on this device, or on its way here.
struct Download: Codable, Identifiable, Hashable {
    enum Kind: String, Codable { case song, movie, episode, clip }
    enum State: Codable, Hashable { case waiting, done, failed(String) }

    let id: String
    let kind: Kind
    let title: String
    let detail: String
    /// The file's own type ("FLAC", "MKV").
    var container = ""
    /// Artwork, subtitles and lyrics kept with it, by their address on the PC.
    var extras: [String] = []
    var quality = "original"
    var label = "Original"
    /// What it will probably take up, in bytes. 0 when unknown.
    var expected = 0.0
    var state = State.waiting
    var file: String?
    var bytes = 0.0
    var at = Date().timeIntervalSince1970
    /// The address the PC had when this was asked for.
    var host = ""

    var isVideo: Bool { kind != .song }

    init(_ t: Track) {
        id = t.id; kind = .song; title = t.title; detail = [t.artist, t.album].compactMap { $0 }.joined(separator: " · "); container = t.container ?? ""
        extras = [t.art, "/api/lyrics/\(t.id)"].compactMap { $0 }
    }
    init(_ m: Movie) {
        id = m.id; kind = .movie; title = m.title; detail = m.year.map(String.init) ?? "Movie"; container = m.container ?? ""
        extras = [m.posterUrl, m.backdropUrl].compactMap { $0 } + (m.subtitles ?? []).map(\.url)
    }
    init(_ e: Episode, of s: Show) {
        id = e.id; kind = .episode; title = e.title; detail = "\(s.title) · S\(e.season) E\(e.episode)"; container = e.container ?? ""
        extras = [e.thumbUrl, s.posterUrl, s.backdropUrl].compactMap { $0 } + (e.subtitles ?? []).map(\.url)
    }
    init(_ v: MusicVideo) {
        id = v.id; kind = .clip; title = v.title; detail = v.artist ?? "Music video"; container = v.container ?? ""
        extras = v.hasArt == true ? ["/api/art/\(v.id)?kind=thumb"] : []
    }
}

/// Downloads run in the background, also with the app closed, and carry on after losing the connection.
/// A video first waits for the PC to make a copy this device can play (docs/API.md, "Copies for offline watching").
@MainActor @Observable
final class Downloads: NSObject {
    nonisolated static let sessionID = "com.amosley.signal.downloads"

    struct Choice: Decodable, Hashable { let id: String; let label: String; var bytes: Double }
    private struct Choices: Decodable { let choices: [Choice] }
    private struct Status: Decodable { let state: String; let progress: Double }
    struct Problem: Error { let text: String }

    private(set) var items: [String: Download] = [:]
    /// How much has arrived, and how far the PC is with preparing. Apart from `items`, which every row in the library looks at.
    private(set) var received: [String: Double] = [:]
    private(set) var preparing: [String: Double] = [:]
    var wifiOnly: Bool { didSet { UserDefaults.standard.set(wifiOnly, forKey: "wifiOnly") } }
    var cdSongs: Bool { didSet { UserDefaults.standard.set(cdSongs, forKey: "cdSongs") } }

    @ObservationIgnored weak var app: AppModel?
    @ObservationIgnored private var session: URLSession!
    @ObservationIgnored private var asked = Set<String>()
    @ObservationIgnored private var kept = Set<String>()
    @ObservationIgnored private var fetching = Set<String>()
    /// How many looks in a row the PC wasn't working on something we're waiting for.
    @ObservationIgnored private var idle: [String: Int] = [:]
    @ObservationIgnored private var watching: Task<Void, Never>?
    @ObservationIgnored private var settled = false
    @ObservationIgnored private let folder = URL.applicationSupportDirectory.appending(path: "Downloads", directoryHint: .isDirectory)
    private var extras: URL { folder.appending(path: "extras", directoryHint: .isDirectory) }
    private var index: URL { folder.appending(path: "index.json") }

    override init() {
        wifiOnly = UserDefaults.standard.object(forKey: "wifiOnly") as? Bool ?? true
        cdSongs = UserDefaults.standard.bool(forKey: "cdSongs")
        super.init()
        try? FileManager.default.createDirectory(at: extras, withIntermediateDirectories: true)
        // They're on the PC anyway, so they don't belong in an iCloud backup.
        var f = folder, v = URLResourceValues()
        v.isExcludedFromBackup = true
        try? f.setResourceValues(v)
        if let d = try? Data(contentsOf: index), let all = try? JSONDecoder().decode([Download].self, from: d) { items = Dictionary(all.map { ($0.id, $0) }) { a, _ in a } }
        kept = Set((try? FileManager.default.contentsOfDirectory(atPath: extras.path)) ?? [])
        let c = URLSessionConfiguration.background(withIdentifier: Self.sessionID)
        c.httpMaximumConnectionsPerHost = 5
        // The PC answers when a video is ready, which can take it hours.
        c.timeoutIntervalForRequest = 24 * 3600
        session = URLSession(configuration: c, delegate: self, delegateQueue: .main)
    }

    private func save() { try? JSONEncoder().encode(Array(items.values)).write(to: index, options: .atomic) }

    // MARK: What's here

    /// The file on this device, if it's completely here.
    func file(_ id: String) -> URL? {
        guard let d = items[id], d.state == .done, let name = d.file else { return nil }
        return folder.appending(path: name)
    }
    func has(_ id: String) -> Bool { items[id]?.state == .done }

    private static func name(_ path: String) -> String { SHA256.hash(data: Data(path.utf8)).prefix(16).map { String(format: "%02x", $0) }.joined() }
    /// A picture, subtitle or lyrics kept with a download.
    func extra(_ path: String) -> URL? {
        guard !kept.isEmpty else { return nil }
        let n = Self.name(path)
        return kept.contains(n) ? extras.appending(path: n) : nil
    }

    var used: Double { items.values.reduce(0) { $0 + $1.bytes } }
    var free: Double { Double((try? folder.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]))?.volumeAvailableCapacityForImportantUsage ?? 0) }

    // MARK: Asking

    /// The sizes to choose from, added up when it's several videos.
    func choices(for ids: [String]) async throws -> [(choice: Choice, each: [String: Choice])] {
        guard let app else { return [] }
        var all: [String: [Choice]] = [:]
        for id in ids {
            do { all[id] = try await app.get(Choices.self, "/api/offline/\(id)", timeout: 90).choices } catch let f as AppModel.Failure {
                throw Problem(text: f.status == 404 ? "To download videos, update Signal Agent on \(app.pcName) to 1.0.77 or newer." : f.message ?? "\(app.pcName) can't prepare this video.")
            } catch { throw Problem(text: "Can't reach \(app.pcName).") }
        }
        return ["original", "1080", "720", "480"].compactMap { q in
            // A file that's already smaller than this stays as it is.
            let each = all.compactMapValues { c in c.first { $0.id == q } ?? c.first }
            guard let label = all.values.lazy.compactMap({ $0.first { $0.id == q }?.label }).first else { return nil }
            return (Choice(id: q, label: label, bytes: each.values.reduce(0) { $0 + $1.bytes }), each)
        }
    }

    /// Starts them. Returns why not, if there isn't room.
    @discardableResult
    func add(_ list: [Download]) -> String? {
        let new = list.filter { d in if case .failed = items[d.id]?.state { true } else { items[d.id] == nil } }
        let need = new.reduce(0) { $0 + $1.expected } + items.values.filter { $0.state == .waiting }.reduce(0) { $0 + max(0, $1.expected - (received[$1.id] ?? 0) * $1.expected) }
        if need + 1e9 > free { return "Not enough space: this needs \(size(need)) and \(size(free)) is free." }
        for (i, d) in new.enumerated() {
            var d = d
            d.state = .waiting
            if d.kind == .song { d.quality = ["OGG", "OPUS"].contains(d.container.uppercased()) ? "apple" : cdSongs ? "16-44" : "original"; d.label = cdSongs ? "CD quality" : "Original" }
            // Whole seconds are when you asked, the rest its place in the season or album.
            d.at = Date().timeIntervalSince1970.rounded(.down) + Double(min(i, 999)) / 1000
            items[d.id] = d
            start(d.id)
        }
        save()
        fetchExtras()
        return nil
    }

    private func start(_ id: String) {
        guard let app, var d = items[id], let url = app.url(d.isVideo ? "/api/offline/\(id)/file?q=\(d.quality)" : "/api/download/\(id)?quality=\(d.quality)") else { return }
        d.host = app.host
        items[id] = d
        asked.insert(id)
        var r = URLRequest(url: url, timeoutInterval: 24 * 3600)
        r.allowsCellularAccess = !wifiOnly
        // Carry on where it broke off, if it did.
        let begun = try? Data(contentsOf: rest(id))
        try? FileManager.default.removeItem(at: rest(id))
        let t = begun.map { session.downloadTask(withResumeData: $0) } ?? session.downloadTask(with: r)
        t.taskDescription = id
        t.resume()
        watch()
    }

    /// What's needed to carry on with a download that broke off.
    private func rest(_ id: String) -> URL { folder.appending(path: Self.name(id) + ".rest") }

    func retry(_ ids: [String]) {
        for id in ids { if case .failed = items[id]?.state { items[id]?.state = .waiting; start(id) } }
        save()
    }

    /// Stops it, or deletes it if it's here.
    func remove(_ ids: [String]) {
        let gone = Set(ids)
        for id in ids {
            guard let d = items.removeValue(forKey: id) else { continue }
            received[id] = nil; preparing[id] = nil; asked.remove(id)
            if let f = d.file { try? FileManager.default.removeItem(at: folder.appending(path: f)) }
            try? FileManager.default.removeItem(at: rest(id))
            if d.isVideo, d.state != .done { release(d) }
        }
        session.getAllTasks { $0.filter { gone.contains($0.taskDescription ?? "") }.forEach { $0.cancel() } }
        let wanted = Set(items.values.flatMap(\.extras).map(Self.name))
        for n in kept.subtracting(wanted) { try? FileManager.default.removeItem(at: extras.appending(path: n)); kept.remove(n) }
        save()
    }

    /// The PC can delete its copy.
    private func release(_ d: Download) { Task { try? await app?.request("/api/offline/\(d.id)/done?q=\(d.quality)", body: [:]) } }

    /// Asks again for something iOS is only waiting on: once the PC has been gone, its own next try can be a long time off.
    private func restart(_ id: String, _ t: URLSessionDownloadTask) {
        idle[id] = nil
        asked.insert(id)
        t.cancel { data in
            Task { @MainActor in
                guard self.items[id]?.state == .waiting else { return }
                if let data { try? data.write(to: self.rest(id)) }
                self.received[id] = nil
                self.start(id)
            }
        }
    }

    /// After connecting: carry on with whatever isn't running (the app was force-closed, or the PC has another address now).
    /// `back`: the PC was out of reach until now.
    func resume(back: Bool) {
        session.getAllTasks { tasks in
            let running = Dictionary(tasks.compactMap { t in t.taskDescription.map { ($0, t) } }) { a, _ in a }
            Task { @MainActor in
                guard let app = self.app else { return }
                for d in self.items.values.sorted(by: { $0.at < $1.at }) where d.state == .waiting {
                    if back, d.host == app.host, let t = running[d.id] as? URLSessionDownloadTask { self.restart(d.id, t); continue }
                    if d.host != app.host { running[d.id]?.cancel(); self.received[d.id] = nil; try? FileManager.default.removeItem(at: self.rest(d.id)) } else if running[d.id] != nil || self.asked.contains(d.id) { continue }
                    self.start(d.id)
                }
                self.save()
                self.watch()
                self.fetchExtras()
            }
        }
    }

    /// How far the PC is, for the videos it still has to prepare. Only while you're looking.
    private func watch() {
        guard watching == nil else { return }
        watching = Task {
            defer { watching = nil }
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(2))
                let open = items.values.filter { $0.isVideo && $0.state == .waiting && received[$0.id] == nil }.sorted { $0.at < $1.at }
                if open.isEmpty { return }
                for d in open.prefix(3) {
                    guard let s = try? await app?.get(Status.self, "/api/offline/\(d.id)/status?q=\(d.quality)", timeout: 8) else { break }
                    preparing[d.id] = s.state == "preparing" ? s.progress : nil
                    idle[d.id] = s.state == "preparing" || s.state == "queued" ? 0 : (idle[d.id] ?? 0) + 1
                    if idle[d.id]! >= 5, let t = await session.allTasks.first(where: { $0.taskDescription == d.id }) as? URLSessionDownloadTask, received[d.id] == nil { restart(d.id, t) }
                }
            }
        }
    }

    private func fetchExtras() {
        let missing = Set(items.values.flatMap(\.extras)).filter { !kept.contains(Self.name($0)) && !fetching.contains($0) }
        guard !missing.isEmpty else { return }
        fetching.formUnion(missing)
        Task {
            for path in missing {
                defer { fetching.remove(path) }
                guard let url = app?.url(path), let (d, r) = try? await URLSession.shared.data(from: url), (r as? HTTPURLResponse)?.statusCode == 200 else { continue }
                let n = Self.name(path)
                if (try? d.write(to: extras.appending(path: n))) != nil { kept.insert(n) }
            }
        }
    }

    /// Woken in the background: stay awake until what arrived has been put away.
    func settle() async {
        for _ in 0..<40 where !settled { try? await Task.sleep(for: .milliseconds(500)) }
        settled = false
    }
}

extension Downloads: URLSessionDownloadDelegate {
    nonisolated func urlSession(_ s: URLSession, downloadTask t: URLSessionDownloadTask, didWriteData _: Int64, totalBytesWritten n: Int64, totalBytesExpectedToWrite all: Int64) {
        MainActor.assumeIsolated {
            guard let id = t.taskDescription, let d = items[id], (t.response as? HTTPURLResponse)?.statusCode ?? 200 < 300 else { return }
            let total = all > 0 ? Double(all) : d.expected
            let now = total > 0 ? min(0.99, Double(n) / total) : 0
            // Whole percents are enough, and much less work than every piece that arrives.
            if received[id].map({ Int($0 * 100) != Int(now * 100) }) ?? true { received[id] = now }
            if all > 0, d.expected != Double(all) { items[id]?.expected = Double(all) }
        }
    }

    nonisolated func urlSession(_ s: URLSession, downloadTask t: URLSessionDownloadTask, didFinishDownloadingTo tmp: URL) {
        // The file is gone when this returns, so it's moved right here.
        MainActor.assumeIsolated {
            guard let id = t.taskDescription, var d = items[id] else { return }
            let r = t.response as? HTTPURLResponse
            defer { items[id] = d; received[id] = nil; preparing[id] = nil; asked.remove(id); save() }
            guard let r, (200..<300).contains(r.statusCode) else {
                let said = (try? Data(contentsOf: tmp)).flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }?["message"] as? String
                d.state = .failed(said ?? (r?.statusCode == 404 ? "It isn't on the PC any more." : "The PC couldn't send it."))
                return
            }
            let changed = r.value(forHTTPHeaderField: "X-Signal-Quality").map { $0 != "original" } ?? false
            let name = "\(Self.name(id)).\(d.isVideo ? "mp4" : changed || d.container.isEmpty ? "flac" : d.container.lowercased())"
            let to = folder.appending(path: name)
            do {
                try? FileManager.default.removeItem(at: to)
                try FileManager.default.moveItem(at: tmp, to: to)
                d.file = name
                d.bytes = Double((try? to.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0)
                d.state = .done
                if d.isVideo { release(d) }
            } catch { d.state = .failed("Couldn't save it. Is there enough space?") }
        }
    }

    nonisolated func urlSession(_ s: URLSession, task t: URLSessionTask, didCompleteWithError e: Error?) {
        MainActor.assumeIsolated {
            guard let e, (e as? URLError)?.code != .cancelled, let id = t.taskDescription, items[id]?.state == .waiting else { return }
            received[id] = nil; preparing[id] = nil; asked.remove(id)
            let lost: Set<URLError.Code> = [.timedOut, .cannotFindHost, .cannotConnectToHost, .networkConnectionLost, .dnsLookupFailed, .notConnectedToInternet, .dataNotAllowed, .internationalRoamingOff, .callIsActive]
            if let u = e as? URLError, lost.contains(u.code) {
                // The PC is asleep or out of reach: it stays in line, and carries on once the PC answers (`resume`).
                try? u.downloadTaskResumeData?.write(to: rest(id))
                Task { try? await Task.sleep(for: .seconds(15)); await app?.load() }
            } else { items[id]?.state = .failed(e.localizedDescription) }
            save()
        }
    }

    nonisolated func urlSessionDidFinishEvents(forBackgroundURLSession s: URLSession) { MainActor.assumeIsolated { settled = true } }
}

@MainActor let device = UIDevice.current.userInterfaceIdiom == .pad ? "iPad" : "iPhone"

/// "7.6 GB"
func size(_ bytes: Double) -> String { Int64(max(0, bytes)).formatted(.byteCount(style: .file)) }

// MARK: Buttons

/// Download, how far it is, and removing it: for one song or video, an album or a season.
struct DownloadButton: View {
    let items: [Download]
    /// "Season 1": says what it's about when it's more than one.
    var what: String?
    /// Just an icon, for rows.
    var small = false
    @Environment(AppModel.self) private var app
    @Environment(\.accent) private var accent
    @State private var choices: [(choice: Downloads.Choice, each: [String: Downloads.Choice])] = []
    @State private var asking = false
    @State private var busy = false
    @State private var problem: String?

    private enum Now { case none, going(Double?), done, failed(String) }

    private var now: Now {
        let dl = app.downloads
        let mine = items.map { dl.items[$0.id]?.state }
        if mine.contains(.waiting) {
            if items.count == 1 { return .going(dl.received[items[0].id]) }
            let sum = items.reduce(0.0) { $0 + (dl.has($1.id) ? 1 : dl.received[$1.id] ?? 0) }
            return .going(sum / Double(items.count))
        }
        for case .failed(let why)? in mine { return .failed(why) }
        return !mine.isEmpty && mine.allSatisfy { $0 == .done } ? .done : .none
    }

    var body: some View {
        let now = now
        VStack(alignment: .leading, spacing: 8) {
            if small {
                Button { tap(now) } label: { icon(now).frame(width: 40, height: 44).contentShape(.rect) }.buttonStyle(.plain).foregroundStyle(Color.muted).accessibilityLabel(words(now))
            } else {
                Button { tap(now) } label: { HStack(spacing: 8) { icon(now); Text(words(now)).monospacedDigit() } }.buttonStyle(Pill())
                if case .failed(let why) = now { Text(why).font(.ui(13)).foregroundStyle(Color.muted) }
            }
        }
        .disabled(busy)
        .confirmationDialog(title(now), isPresented: $asking, titleVisibility: .visible) { dialog(now) }
        .alert("Can't download", isPresented: Binding { problem != nil } set: { if !$0 { problem = nil } }) { Button("OK") {} } message: { Text(problem ?? "") }
    }

    @ViewBuilder private func icon(_ now: Now) -> some View {
        if busy { ProgressView().controlSize(.small) } else {
            switch now {
            case .none: Image(systemName: small ? "arrow.down.circle" : "arrow.down")
            case .going(let p):
                Circle().stroke(Color.muted.opacity(0.35), lineWidth: 2.5).overlay { Circle().trim(from: 0, to: max(0.04, p ?? 0.04)).stroke(accent.line, style: .init(lineWidth: 2.5, lineCap: .round)).rotationEffect(.degrees(-90)) }.frame(width: 17, height: 17)
            case .done: Image(systemName: "checkmark.circle.fill").foregroundStyle(accent.line)
            case .failed: Image(systemName: "exclamationmark.circle")
            }
        }
    }

    private func words(_ now: Now) -> String {
        let dl = app.downloads
        switch now {
        case .none: return "Download" + (what.map { " " + $0 } ?? "")
        case .done: return what.map { $0.prefix(1).uppercased() + $0.dropFirst() + " downloaded" } ?? "Downloaded"
        case .failed: return "Try download again"
        case .going(let p):
            if items.count > 1 { return "\(items.count { dl.has($0.id) }) of \(items.count) downloaded" }
            if let p { return "Downloading \(Int(p * 100))%" }
            if let p = dl.preparing[items[0].id] { return "\(app.pcName) is preparing it · \(Int(p * 100))%" }
            return app.offline ? "Waiting for \(app.pcName)" : "Waiting"
        }
    }

    private func tap(_ now: Now) {
        switch now {
        case .none:
            // Whatever part of an album or season is already here stays.
            let new = items.filter { app.downloads.items[$0.id] == nil }
            guard new.contains(where: \.isVideo) else { problem = app.downloads.add(new); return }
            busy = true
            Task {
                do { choices = try await app.downloads.choices(for: new.map(\.id)); asking = !choices.isEmpty } catch { problem = (error as? Downloads.Problem)?.text ?? "Something went wrong." }
                busy = false
            }
        case .failed: app.downloads.retry(items.map(\.id))
        case .going, .done: asking = true
        }
    }

    private func title(_ now: Now) -> String {
        let name = what.map { $0 == "album" ? "this album" : $0 } ?? items.first?.title ?? ""
        return switch now { case .none, .failed: "Download \(name)"; case .going: "Downloading \(name)"; case .done: "Remove \(name) from this \(device)?" }
    }

    @ViewBuilder private func dialog(_ now: Now) -> some View {
        let ids = items.map(\.id)
        switch now {
        case .none, .failed:
            ForEach(choices, id: \.choice) { c in
                Button("\(c.choice.label) · about \(size(c.choice.bytes))") {
                    problem = app.downloads.add(items.compactMap { d in
                        guard let q = c.each[d.id] else { return nil }
                        var d = d
                        d.quality = q.id; d.label = q.label; d.expected = q.bytes
                        return d
                    })
                }
            }
        case .going: Button("Stop downloading", role: .destructive) { app.downloads.remove(ids.filter { !app.downloads.has($0) }) }
        case .done: Button("Remove from this \(device)", role: .destructive) { app.downloads.remove(ids) }
        }
    }
}

// MARK: Pages

/// What's on this device.
struct DownloadsPage: View {
    @Environment(AppModel.self) private var app
    @Environment(MusicPlayer.self) private var music
    @Environment(Nav.self) private var nav
    @State private var asking = false

    var body: some View {
        let all = app.downloads.items.values.sorted { (-$0.at.rounded(.down), $0.at) < (-$1.at.rounded(.down), $1.at) }
        let going = all.filter { $0.state != .done }
        let videos = all.filter { $0.isVideo && $0.state == .done }
        let songs = all.filter { !$0.isVideo && $0.state == .done }
        Page(title: "Downloads") {
            Text("\(size(app.downloads.used)) used · \(size(app.downloads.free)) free on this \(device)").foregroundStyle(Color.muted)
            if all.isEmpty { Text("Nothing here yet. Tap Download on a movie, episode, season or album to have it with you without a connection.").foregroundStyle(Color.muted) }
            section("On the way", going) { _ in }
            section("Movies and shows", videos) { nav.video = VideoRequest(id: $0.id) }
            section("Music", songs) { d in
                let ids = Set(songs.map(\.id)), order = Dictionary(uniqueKeysWithValues: songs.enumerated().map { ($1.id, $0) })
                let tracks = app.catalog.tracks.filter { ids.contains($0.id) }.sorted { order[$0.id]! < order[$1.id]! }
                if let i = tracks.firstIndex(where: { $0.id == d.id }) { music.play(tracks, at: i) }
            }
            if !all.isEmpty { Button("Remove all downloads") { asking = true }.buttonStyle(Pill()).padding(.top, 10) }
        }
        .confirmationDialog("Remove all downloads from this \(device)?", isPresented: $asking, titleVisibility: .visible) { Button("Remove all", role: .destructive) { app.downloads.remove(all.map(\.id)) } } message: { Text("Everything stays on \(app.pcName).") }
    }

    @ViewBuilder private func section(_ title: String, _ list: [Download], _ open: @escaping (Download) -> Void) -> some View {
        if !list.isEmpty {
            Text(title).font(.ui(20, .bold)).accessibilityAddTraits(.isHeader)
            LazyVStack(spacing: 6) { ForEach(list) { DownloadRow(item: $0, open: open) } }
        }
    }
}

private struct DownloadRow: View {
    let item: Download
    let open: (Download) -> Void
    var body: some View {
        HStack(spacing: 4) {
            Button { open(item) } label: {
                HStack(spacing: 12) {
                    Art(path: item.extras.first { $0.contains("/art/") }, title: "").frame(width: item.kind == .movie ? 40 : item.isVideo ? 88 : 48, height: item.kind == .movie ? 60 : 50).clipShape(.rect(cornerRadius: 10))
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.title).font(.ui(16, .semibold)).lineLimit(1)
                        Text([item.bytes > 0 ? size(item.bytes) : nil, item.detail, item.isVideo ? item.label : nil].compactMap { $0 }.joined(separator: " · ")).font(.ui(13)).foregroundStyle(Color.muted).lineLimit(1)
                        if case .failed(let why) = item.state { Text(why).font(.ui(13)).foregroundStyle(Color.muted).lineLimit(2) }
                    }
                    Spacer(minLength: 0)
                }.contentShape(.rect)
            }.buttonStyle(.plain).disabled(item.state != .done)
            DownloadButton(items: [item], small: true)
        }
    }
}

/// Shown while the PC can't be reached.
struct OfflineBar: View {
    @Environment(AppModel.self) private var app
    @Environment(Nav.self) private var nav
    @State private var trying = false
    var body: some View {
        if app.offline {
            VStack(alignment: .leading, spacing: 12) {
                Label("Can't reach \(app.pcName)", systemImage: "wifi.slash").font(.ui(16, .semibold))
                Text(app.downloads.items.isEmpty ? "Your library will play again once it's back." : "What you've downloaded still plays.").foregroundStyle(Color.muted)
                HStack {
                    if !app.downloads.items.isEmpty, nav.path.last != .downloads { Button("Downloads") { nav.open(.downloads) }.buttonStyle(Pill(.accent)) }
                    Button(trying ? "Trying…" : "Try again") { trying = true; Task { await app.load(); trying = false } }.buttonStyle(Pill(.on)).disabled(trying)
                }
            }.padding(18).frame(maxWidth: .infinity, alignment: .leading).background(Color.card, in: .rect(cornerRadius: 24))
        }
    }
}
