import Foundation

// The catalogue as the PC agent sends it (docs/API.md). Anything the agent may leave out is optional.

struct Track: Decodable, Identifiable, Hashable {
    let id: String
    let title: String
    var artist: String?
    var album: String?
    var albumArtist: String?
    var year: Int?
    var disc: Int?
    var track: Int?
    var durationMs: Double?
    var container: String?
    var codec: String?
    var bitDepth: Int?
    var sampleRate: Double?
    var mtime: Double?
    var addedAt: Double?
    var genres: [String]?
    var hasArt: Bool?

    var seconds: Double { (durationMs ?? 0) / 1000 }
    var albumKey: String { "\((albumArtist ?? artist ?? "").lowercased())|\((album ?? "").lowercased())" }
    var art: String? { hasArt == true ? "/api/art/\(id)?kind=cover&v=\(Int64(mtime ?? 0))" : nil }
    var quality: String {
        var parts = [container].compactMap { $0 }
        if let bitDepth, let sampleRate { parts.append("\(bitDepth)-bit / \((sampleRate / 1000).formatted(.number.precision(.fractionLength(0...1)))) kHz") }
        return parts.joined(separator: " · ")
    }
}

struct Subtitle: Decodable, Hashable {
    let id: String
    var language: String?
    var label: String?
    let url: String
}

struct MusicVideo: Decodable, Identifiable, Hashable {
    let id: String
    let title: String
    var artist: String?
    var durationMs: Double?
    var container: String?
    var addedAt: Double?
    var hasArt: Bool?
}

struct Movie: Decodable, Identifiable, Hashable {
    let id: String
    let title: String
    var year: Int?
    var durationMs: Double?
    var genres: [String]?
    var director: String?
    var synopsis: String?
    var cast: [String]?
    var rating: Double?
    var certificate: String?
    var posterUrl: String?
    var backdropUrl: String?
    var viewOffsetMs: Double?
    var watched: Bool?
    var lastViewedAt: Double?
    var width: Int?
    var height: Int?
    var size: Double?
    var container: String?
    var addedAt: Double?
    var subtitles: [Subtitle]?
    /// Other files of the same movie, folded under this one by `folded`. The PC doesn't send this.
    var copies: [Movie]?

    var all: [Movie] { [self] + (copies ?? []) }

    /// "4K · MKV · 24.1 GB"
    var copyName: String {
        let sharp: String? = switch width ?? 0 { case 3200...: "4K"; case 1800...: "1080p"; case 1200...: "720p"; case 1...: "SD"; default: nil }
        let parts = [sharp, container, size.map { ($0 / 1e9).formatted(.number.precision(.fractionLength(1))) + " GB" }].compactMap { $0 }
        return parts.isEmpty ? "Copy" : parts.joined(separator: " · ")
    }

    /// Copies of the same length share one place; a longer cut keeps its own. The PC does the same (docs/API.md).
    func sharesPlace(with other: Movie) -> Bool {
        guard let mine = durationMs, let theirs = other.durationMs, mine > 0 else { return id == other.id }
        return abs(mine - theirs) <= mine * 0.02
    }

    /// One entry per movie: the copy you're watching, else the sharpest, else the biggest (same rule as the Android app).
    static func folded(_ movies: [Movie]) -> [Movie] {
        func key(_ m: Movie) -> String {
            let name = m.title.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: nil).filter { $0.isLetter || $0.isNumber }
            return name.isEmpty ? m.id : "\(name)|\(m.year ?? 0)"
        }
        let groups = Dictionary(grouping: movies, by: key)
        var done = Set<String>()
        return movies.compactMap { m in
            let k = key(m)
            guard done.insert(k).inserted, var g = groups[k] else { return nil }
            g.sort { ($0.lastViewedAt ?? 0, $0.width ?? 0, $0.size ?? 0, $1.id) > ($1.lastViewedAt ?? 0, $1.width ?? 0, $1.size ?? 0, $0.id) }
            g[0].copies = g.count > 1 ? Array(g.dropFirst()) : nil
            return g[0]
        }
    }
}

struct Episode: Decodable, Identifiable, Hashable {
    let id: String
    let season: Int
    let episode: Int
    let title: String
    var summary: String?
    var durationMs: Double?
    var viewOffsetMs: Double?
    var watched: Bool?
    var lastViewedAt: Double?
    var container: String?
    var addedAt: Double?
    var thumbUrl: String?
    var subtitles: [Subtitle]?
}

struct Season: Decodable, Hashable {
    let number: Int
    var episodes: [Episode]
    var name: String { number == 0 ? "Specials" : "Season \(number)" }
}

struct Show: Decodable, Identifiable, Hashable {
    let id: String
    let title: String
    var year: Int?
    var genres: [String]?
    var synopsis: String?
    var cast: [String]?
    var rating: Double?
    var certificate: String?
    var posterUrl: String?
    var backdropUrl: String?
    var seasons: [Season]

    /// In watch order, specials last.
    var episodes: [Episode] { orderedSeasons.flatMap { $0.episodes.sorted { $0.episode < $1.episode } } }
    var orderedSeasons: [Season] { seasons.sorted { ($0.number == 0 ? .max : $0.number) < ($1.number == 0 ? .max : $1.number) } }
    var addedAt: Double { seasons.flatMap(\.episodes).compactMap(\.addedAt).max() ?? 0 }

    /// The one in progress, else the first unwatched after the last one finished.
    var next: Episode? {
        let all = episodes
        if let going = all.filter(\.started).max(by: { ($0.lastViewedAt ?? 0) < ($1.lastViewedAt ?? 0) }) { return going }
        guard let last = all.indices.filter({ all[$0].watched == true }).max(by: { (all[$0].lastViewedAt ?? 0, $0) < (all[$1].lastViewedAt ?? 0, $1) }) else { return all.first }
        return all[(last + 1)...].first { $0.watched != true }
    }
}

struct Catalog: Decodable {
    var tracks: [Track] = []
    var videos: [MusicVideo] = []
    var movies: [Movie] = []
    var shows: [Show] = []
}

protocol Watchable {
    var durationMs: Double? { get }
    var viewOffsetMs: Double? { get set }
    var watched: Bool? { get set }
    var lastViewedAt: Double? { get set }
}

extension Watchable {
    /// Less than a minute in isn't really started (same rule as the Android app).
    var started: Bool { watched != true && (viewOffsetMs ?? 0) >= 60_000 }
    var progress: Double { started && (durationMs ?? 0) > 0 ? min(1, (viewOffsetMs ?? 0) / durationMs!) : 0 }
    var left: String { minutes((durationMs ?? 0) - (viewOffsetMs ?? 0)) + " left" }

    mutating func mark(positionMs: Double, watched done: Bool) {
        viewOffsetMs = done ? 0 : positionMs
        watched = done
        lastViewedAt = Date().timeIntervalSince1970 * 1000
    }
}

extension Movie: Watchable {}
extension Episode: Watchable {}

struct Album: Identifiable, Hashable {
    let id: String
    let title: String
    let artist: String?
    let year: Int?
    let tracks: [Track]
    var art: String? { tracks.lazy.compactMap(\.art).first }
    var addedAt: Double { tracks.compactMap(\.addedAt).max() ?? 0 }
}

struct Artist: Identifiable, Hashable {
    let id: String
    let name: String
    let tracks: [Track]
    var art: String? { tracks.lazy.compactMap(\.art).first }
}

struct LyricLine: Decodable, Hashable {
    let t: Double
    let text: String
}

struct Lyrics: Decodable {
    var lines: [LyricLine]
    var translation: [LyricLine]?
    var synced: Bool?
}

/// What the PC can do with a video (`GET /api/play/:id`).
struct PlayInfo: Decodable {
    struct Audio: Decodable, Hashable { let index: Int; let label: String; var `default`: Bool? }
    struct Quality: Decodable, Hashable { let id: String; let label: String }
    var canConvert = false
    var webSafe: Bool?
    var audio: [Audio]?
    var qualities: [Quality]?
    var subtitles: [Subtitle]?
}

func minutes(_ ms: Double) -> String {
    let m = max(0, Int((ms / 60_000).rounded()))
    return m >= 60 ? "\(m / 60)h \(String(format: "%02d", m % 60))m" : "\(max(1, m)) min"
}

func clock(_ seconds: Double) -> String {
    let s = seconds.isFinite ? max(0, Int(seconds)) : 0
    return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
}

func plural(_ n: Int, _ word: String) -> String { "\(n.formatted()) \(word)\(n == 1 ? "" : "s")" }
