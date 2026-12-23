import Network
import Observation
import Security
import SwiftUI
import UIKit

/// The connection to the PC, the library, and the settings.
@MainActor @Observable
final class AppModel {
    enum Phase: Equatable { case welcome, loading, ready, unreachable }

    var phase: Phase = .welcome
    var host: String { didSet { UserDefaults.standard.set(host, forKey: "host") } }
    var pcName: String { didSet { UserDefaults.standard.set(pcName, forKey: "pcName") } }
    var theme: String { didSet { UserDefaults.standard.set(theme, forKey: "theme") } }
    var accentKey: String { didSet { UserDefaults.standard.set(accentKey, forKey: "accent") } }
    /// Movies and shows saved for later, newest first. Kept on this device, like on the Android app.
    private(set) var saved: [String] { didSet { UserDefaults.standard.set(saved, forKey: "saved") } }
    /// Discover's "Not tonight": when each title was put off.
    var skipped: [String: Double] { didSet { UserDefaults.standard.set(skipped, forKey: "skipped") } }
    private(set) var token: String?
    /// The PC can't be reached; the library is the one from last time.
    private(set) var offline = false
    let downloads = Downloads()

    private(set) var catalog = Catalog()
    private(set) var albums: [Album] = []
    private(set) var artists: [Artist] = []

    init() {
        let d = UserDefaults.standard
        host = d.string(forKey: "host") ?? ""
        pcName = d.string(forKey: "pcName") ?? "your PC"
        theme = d.string(forKey: "theme") ?? "system"
        accentKey = d.string(forKey: "accent") ?? "lime"
        saved = d.stringArray(forKey: "saved") ?? []
        skipped = d.dictionary(forKey: "skipped") as? [String: Double] ?? [:]
        token = Keychain.read()
        if token != nil, !host.isEmpty { phase = .loading }
        pending = d.data(forKey: "pending").flatMap { try? JSONDecoder().decode([String: Place].self, from: $0) } ?? [:]
        downloads.app = self
    }

    // MARK: Talking to the agent

    struct Failure: Error { let status: Int; var message: String? }

    /// Accepts "192.168.1.20", "192.168.1.20:8765" or a pasted "http://…/app".
    static func address(_ typed: String) -> String {
        var s = typed.trimmingCharacters(in: .whitespaces)
        if let r = s.range(of: "://") { s = String(s[r.upperBound...]) }
        s = String(s.prefix { $0 != "/" })
        return s.isEmpty || s.contains(":") ? s : s + ":8765"
    }

    func url(_ path: String, auth: Bool = true) -> URL? {
        if path.hasPrefix("http") { return URL(string: path) }
        var c = URLComponents(string: "http://\(host)\(path)")
        if auth, let token {
            let items = c?.queryItems ?? []
            c?.queryItems = items + [URLQueryItem(name: "token", value: token)]
        }
        return c?.url
    }

    @discardableResult
    func request(_ path: String, body: [String: Any]? = nil, timeout: TimeInterval = 20) async throws -> Data {
        guard let url = url(path, auth: false) else { throw URLError(.badURL) }
        var r = URLRequest(url: url, timeoutInterval: timeout)
        if let token { r.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let body {
            r.httpMethod = "POST"
            r.setValue("application/json", forHTTPHeaderField: "Content-Type")
            r.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let (data, response) = try await URLSession.shared.data(for: r)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        if status == 401, token != nil { disconnect() }
        guard (200..<300).contains(status) else { throw Failure(status: status, message: (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["message"] as? String) }
        return data
    }

    func get<T: Decodable>(_ type: T.Type, _ path: String, timeout: TimeInterval = 20) async throws -> T {
        try JSONDecoder().decode(type, from: await request(path, timeout: timeout))
    }

    // MARK: Pairing

    struct Info: Decodable { let name: String }
    struct PairStart: Decodable { let requestId: String; let code: String }
    struct PairStatus: Decodable { let status: String; var token: String? }

    /// Shows a code through `onCode`, then waits until it's approved on the PC. Returns an explanation if it wasn't.
    func pair(with typed: String, onCode: (String) -> Void) async -> String? {
        host = Self.address(typed)
        do {
            pcName = try await get(Info.self, "/api/info", timeout: 8).name
            let start = try JSONDecoder().decode(PairStart.self, from: await request("/api/pair/start", body: ["deviceName": UIDevice.current.name]))
            onCode(start.code)
            while !Task.isCancelled {
                try await Task.sleep(for: .seconds(1.5))
                // A missed check (the PC busy, Wi-Fi blinking) isn't the end of pairing.
                guard let s = try? await get(PairStatus.self, "/api/pair/status/\(start.requestId)") else { continue }
                switch s.status {
                case "approved":
                    guard let t = s.token else { continue }
                    token = t
                    Keychain.write(t)
                    // Its own task: loading closes the connecting screen, which cancels this one.
                    await Task { await load() }.value
                    return nil
                case "denied": return "That wasn't approved on \(pcName)."
                case "expired": return "That code ran out. Try again."
                default: continue
                }
            }
            return nil
        } catch is CancellationError {
            return nil
        } catch {
            return "Can't reach a PC at \(host). Check that Signal Agent is running and that you're on the same Wi-Fi, or that Tailscale is on."
        }
    }

    #if DEBUG
    func useForTesting(token t: String) { token = t; phase = .loading }
    #endif

    func disconnect() {
        token = nil
        Keychain.write(nil)
        setCatalog(Catalog())
        try? FileManager.default.removeItem(at: Self.lastCatalog)
        pending = [:]
        offline = false
        phase = .welcome
    }

    // MARK: Saved and Discover

    /// A movie counts as saved whichever of its copies you saved.
    private func ids(_ id: String) -> [String] { entry(id)?.all.map(\.id) ?? [id] }
    func isSaved(_ id: String) -> Bool { ids(id).contains { saved.contains($0) } }
    func toggleSaved(_ id: String) {
        let mine = ids(id), was = isSaved(id)
        saved = (was ? [] : [id]) + saved.filter { !mine.contains($0) }
    }
    func skip(_ id: String) {
        let now = Date().timeIntervalSince1970
        skipped = skipped.filter { now - $0.value < Pick.skipSeconds }.merging([id: now]) { $1 }
    }

    // MARK: Library

    func load() async {
        if catalog.tracks.isEmpty && catalog.movies.isEmpty && catalog.shows.isEmpty {
            phase = .loading
            // The library from last time, so the app opens at once, also without the PC.
            let last = await Task.detached { (try? Data(contentsOf: Self.lastCatalog)).flatMap { try? JSONDecoder().decode(Catalog.self, from: $0) } }.value
            if let last, token != nil { setCatalog(last); phase = .ready }
        }
        do {
            // A quick question first: a PC that's off shouldn't take a minute to find out about.
            try await request("/api/info", timeout: 8)
            for (id, p) in pending { try await send(id, p) }
            let data = try await request("/api/catalog", timeout: 60)
            let c = try await Task.detached {
                let c = try JSONDecoder().decode(Catalog.self, from: data)
                try? FileManager.default.createDirectory(at: .applicationSupportDirectory, withIntermediateDirectories: true)
                try? data.write(to: Self.lastCatalog, options: .atomic)
                return c
            }.value
            guard token != nil else { return }
            setCatalog(c)
            phase = .ready
            downloads.resume(back: offline)
            offline = false
        } catch {
            guard token != nil else { return }
            if phase != .ready { phase = .unreachable }
            offline = true
        }
    }

    nonisolated private static let lastCatalog = URL.applicationSupportDirectory.appending(path: "catalog.json")

    private func setCatalog(_ c: Catalog) {
        catalog = c
        catalog.movies = Movie.folded(c.movies)
        albums = Dictionary(grouping: c.tracks.filter { $0.album != nil }, by: \.albumKey).map { key, ts in
            let s = ts.sorted { ($0.disc ?? 1, $0.track ?? 999, $0.title) < ($1.disc ?? 1, $1.track ?? 999, $1.title) }
            return Album(id: key, title: s[0].album!, artist: s[0].albumArtist ?? s[0].artist, year: s.compactMap(\.year).max(), tracks: s)
        }.sorted { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
        artists = Dictionary(grouping: c.tracks.filter { $0.artist != nil }, by: { $0.artist!.lowercased() })
            .map { Artist(id: $0, name: $1[0].artist!, tracks: $1) }
            .sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
        for (id, p) in pending { apply(id, p) }
    }

    /// This exact file, also when it's folded under another copy.
    func movie(_ id: String) -> Movie? { entry(id)?.all.first { $0.id == id } }
    /// The movie this file belongs to, with all its copies.
    func entry(_ id: String) -> Movie? { catalog.movies.first { $0.all.contains { $0.id == id } } }
    func show(_ id: String) -> Show? { catalog.shows.first { $0.id == id } }

    struct WatchCard: Identifiable {
        let id: String
        let title: String
        let detail: String
        let art: String?
        let progress: Double
        let at: Double
    }

    /// Movies part-way through, and each show's next episode, for 16 weeks after you last watched.
    var continuing: [WatchCard] {
        let oldest = Date().timeIntervalSince1970 * 1000 - 112 * 864e5
        let movies = catalog.movies.filter(\.started).map {
            WatchCard(id: $0.id, title: $0.title, detail: $0.left, art: $0.backdropUrl ?? $0.posterUrl, progress: $0.progress, at: $0.lastViewedAt ?? 0)
        }
        let shows = catalog.shows.compactMap { s -> WatchCard? in
            guard let at = s.episodes.filter({ $0.watched == true || $0.started }).compactMap(\.lastViewedAt).max(), let e = s.next else { return nil }
            return WatchCard(id: e.id, title: s.title, detail: "S\(e.season) E\(e.episode) · \(e.started ? e.left : e.title)", art: e.thumbUrl ?? s.backdropUrl ?? s.posterUrl, progress: e.progress, at: at)
        }
        return (movies + shows).filter { $0.at > oldest }.sorted { $0.at > $1.at }
    }

    /// Where you were in something, and when.
    struct Place: Codable { let positionMs: Double; let watched: Bool; let at: Double }
    /// What the PC hasn't heard yet, because it couldn't be reached.
    @ObservationIgnored private var pending: [String: Place] = [:] { didSet { UserDefaults.standard.set(try? JSONEncoder().encode(pending), forKey: "pending") } }

    /// Updates the screen at once and tells the PC, which shares it with your other devices. Offline, it's told later.
    func saveProgress(_ id: String, positionMs: Double, watched: Bool) {
        let p = Place(positionMs: positionMs, watched: watched, at: Date().timeIntervalSince1970 * 1000)
        pending[id] = p
        apply(id, p)
        if !offline { Task { try? await send(id, p) } }
    }

    private func send(_ id: String, _ p: Place) async throws {
        do { try await request("/api/progress", body: ["id": id, "positionMs": Int(p.positionMs), "watched": p.watched, "at": Int(p.at)]) } catch is Failure { /* not on the PC any more */ }
        if pending[id]?.at == p.at { pending[id] = nil }
    }

    private func apply(_ id: String, _ p: Place) {
        if let m = movie(id) {
            catalog.movies = Movie.folded(catalog.movies.flatMap { e -> [Movie] in
                var files = e.all
                files[0].copies = nil
                guard files.contains(where: { $0.id == id }) else { return files }
                for i in files.indices where files[i].id == id || m.sharesPlace(with: files[i]) { files[i].mark(positionMs: p.positionMs, watched: p.watched, at: p.at) }
                return files
            })
        } else {
            search: for s in catalog.shows.indices {
                for n in catalog.shows[s].seasons.indices {
                    if let e = catalog.shows[s].seasons[n].episodes.firstIndex(where: { $0.id == id }) {
                        catalog.shows[s].seasons[n].episodes[e].mark(positionMs: p.positionMs, watched: p.watched, at: p.at)
                        break search
                    }
                }
            }
        }
    }

    /// Nothing to play without the PC.
    func missing(_ ids: [String]) -> Bool { offline && !ids.contains { downloads.has($0) } }
}

/// The pairing token, kept in the device's keychain.
enum Keychain {
    private static let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "signal.agent", kSecAttrAccount as String: "token"]

    static func read() -> String? {
        var out: CFTypeRef?
        let q = query.merging([kSecReturnData as String: true]) { $1 }
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let d = out as? Data else { return nil }
        return String(data: d, encoding: .utf8)
    }

    static func write(_ token: String?) {
        SecItemDelete(query as CFDictionary)
        guard let token else { return }
        // Readable while locked, so music keeps going to the next song with the screen off.
        let add = query.merging([kSecValueData as String: Data(token.utf8), kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlock]) { $1 }
        SecItemAdd(add as CFDictionary, nil)
    }
}

/// Finds PCs running Signal Agent on the home network.
@MainActor @Observable
final class PCFinder {
    struct PC: Identifiable, Hashable { let id: String; let address: String }
    private(set) var found: [PC] = []
    private var browser: NWBrowser?
    private var sweeping: Task<Void, Never>?

    func start() {
        guard browser == nil else { return }
        let b = NWBrowser(for: .bonjour(type: "_signal._tcp", domain: nil), using: .tcp)
        b.browseResultsChangedHandler = { [weak self] results, _ in
            Task { @MainActor in results.forEach { self?.resolve($0.endpoint) } }
        }
        b.start(queue: .main)
        browser = b
        // Windows Firewall and some routers block announcements, so also ask each address on the Wi-Fi.
        // Again and again: the first tries fail until you allow finding devices on the network.
        sweeping = Task {
            while !Task.isCancelled, found.isEmpty {
                try? await Task.sleep(for: .seconds(2))
                await sweep()
            }
        }
    }

    func stop() { browser?.cancel(); browser = nil; sweeping?.cancel(); sweeping = nil }

    private func sweep() async {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 1.5
        c.waitsForConnectivity = false
        let session = URLSession(configuration: c)
        defer { session.invalidateAndCancel() }
        let ask: @Sendable (String) async -> PC? = { host in
            guard let url = URL(string: "http://\(host):8765/api/info"), let (data, _) = try? await session.data(from: url),
                  let info = try? JSONDecoder().decode(AppModel.Info.self, from: data) else { return nil }
            return PC(id: info.name, address: "\(host):8765")
        }
        var hosts = Self.neighbours().makeIterator()
        await withTaskGroup(of: PC?.self) { group in
            for _ in 0..<48 { if let host = hosts.next() { group.addTask { await ask(host) } } }
            for await pc in group {
                if let pc, !found.contains(where: { $0.id == pc.id || $0.address == pc.address }) { found.append(pc) }
                if found.isEmpty, !Task.isCancelled, let host = hosts.next() { group.addTask { await ask(host) } }
            }
        }
    }

    /// The other addresses on this Wi-Fi, nearest first: at most the 1,022 of a mesh router's usual range.
    private static func neighbours() -> [String] {
        var list: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&list) == 0 else { return [] }
        defer { freeifaddrs(list) }
        for i in sequence(first: list, next: { $0?.pointee.ifa_next }) {
            guard let i = i?.pointee, String(cString: i.ifa_name) == "en0", i.ifa_addr?.pointee.sa_family == UInt8(AF_INET), let m = i.ifa_netmask else { continue }
            func number(_ a: UnsafeMutablePointer<sockaddr>) -> UInt32 { a.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { UInt32(bigEndian: $0.pointee.sin_addr.s_addr) } }
            let me = number(i.ifa_addr), mask = max(number(m), 0xFFFF_FC00)
            let first = me & mask, last = first | ~mask
            guard last - first > 2 else { return [] }
            return ((first + 1)..<last).filter { $0 != me }
                .sorted { ($0 ^ me) >> 8 < ($1 ^ me) >> 8 }
                .map { "\($0 >> 24).\($0 >> 16 & 255).\($0 >> 8 & 255).\($0 & 255)" }
        }
        return []
    }

    /// Bonjour gives a name; a short connection tells us the address behind it.
    private func resolve(_ endpoint: NWEndpoint) {
        guard case let .service(name, _, _, _) = endpoint, !found.contains(where: { $0.id == name }) else { return }
        let tcp = NWParameters.tcp
        (tcp.defaultProtocolStack.internetProtocol as? NWProtocolIP.Options)?.version = .v4
        let c = NWConnection(to: endpoint, using: tcp)
        c.stateUpdateHandler = { [weak self] state in
            switch state {
            case .ready:
                if case let .hostPort(host, port)? = c.currentPath?.remoteEndpoint {
                    let ip = "\(host)".prefix { $0 != "%" }
                    Task { @MainActor in
                        guard let self, !self.found.contains(where: { $0.id == name }) else { return }
                        self.found.append(PC(id: name, address: "\(ip):\(port)"))
                    }
                }
                c.cancel()
            case .failed, .waiting: c.cancel()
            default: break
            }
        }
        c.start(queue: .main)
    }
}
