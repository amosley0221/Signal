import Foundation

// Ask Signal and Discover: which titles to offer. The same rules as the Android app (core/Ask.kt, core/Discover.kt); change both together.

/// What "something short and funny I haven't seen" means. Worked out on the device, no online service.
struct AskIntent {
    enum Kind { case movie, show, music }
    var kinds: Set<Kind> = []
    /// Each entry is one thing asked for ("funny"), as the genre names that satisfy it. All entries must match.
    var genres: [[String]] = []
    var short = false, long = false
    var maxMinutes: Int?, minMinutes: Int?
    var years: ClosedRange<Int>?
    var unwatched = false, best = false, newest = false
    var person: String?
}

struct AskResults {
    var movies: [Movie] = [], shows: [Show] = [], songs: [Track] = []
    var isEmpty: Bool { movies.isEmpty && shows.isEmpty && songs.isEmpty }
}

enum Ask {
    static let examples = ["Something short and funny", "Scary, under 2 hours", "80s movies I haven't seen", "A good drama series", "Chill music"]

    private static func moods(_ rows: [(String, [String])]) -> [String: [String]] {
        var out: [String: [String]] = [:]
        for (words, genres) in rows { for w in words.split(separator: ",") { out[String(w)] = genres } }
        return out
    }
    private static let videoMoods = moods([
        ("funny,comedy,comedies,hilarious,silly,lighthearted", ["comedy"]),
        ("scary,horror,creepy,spooky,terrifying,frightening", ["horror"]),
        ("sad,emotional,moving,serious,drama,dramas,dramatic", ["drama"]),
        ("romantic,romance,love", ["romance"]),
        ("action,exciting,explosive", ["action", "action & adventure"]),
        ("adventure,adventurous", ["adventure", "action & adventure"]),
        ("tense,thriller,thrillers,suspense,suspenseful,gripping", ["thriller", "suspense"]),
        ("sci-fi,scifi,space,futuristic", ["science fiction", "sci-fi", "sci-fi & fantasy"]),
        ("fantasy,magical", ["fantasy", "sci-fi & fantasy"]),
        ("animated,animation,cartoon,cartoons", ["animation"]),
        ("family,kids,children", ["family", "kids", "children"]),
        ("mystery,mysteries,mysterious,detective,whodunit", ["mystery"]),
        ("crime,gangster,heist", ["crime"]),
        ("documentary,documentaries,docs,factual", ["documentary"]),
        ("war", ["war", "war & politics"]),
        ("western,westerns,cowboy", ["western"]),
        ("historical,history", ["history"]),
        ("musical,musicals", ["musical", "music"]),
    ])
    private static let musicMoods = moods([
        ("chill,calm,relaxing,relaxed,mellow,quiet,sleepy,soft", ["chill", "ambient", "lo-fi", "lofi", "downtempo", "dream pop", "acoustic", "jazz", "soul", "folk", "new age", "classical", "bossa nova"]),
        ("upbeat,party,dance,energetic,workout,happy,hype", ["dance", "electronic", "house", "edm", "pop", "disco", "techno", "funk", "hip-hop", "hip hop", "reggaeton", "synthwave"]),
        ("sad,emotional,heartbreak", ["blues", "ballad", "soul", "singer-songwriter", "emo", "indie folk"]),
        ("romantic,love", ["r&b", "soul", "ballad", "bolero", "bachata"]),
        ("heavy,loud,angry", ["metal", "hard rock", "punk", "hardcore", "industrial"]),
    ])
    private static let filler = Set(("something,anything,some,a,an,the,and,or,but,to,watch,watching,see,play,listen,hear,me,i,im,i'm,for,tonight,now,today,that,that's,thats,is,it,its,it's,with,of,in,on,my,"
        + "mood,want,wanna,find,show,give,any,please,really,very,pretty,kind,sort,from,about,like,feel,feeling,what,should,have,has,one,ones,stuff,thing,things,not,too,made,by,starring,library,got,do,can,you,signal,which,are,were,was,be,quick,time,good").split(separator: ",").map(String.init))
    private static let kindWords: [String: AskIntent.Kind] = {
        var out: [String: AskIntent.Kind] = [:]
        for w in ["movie", "movies", "film", "films"] { out[w] = .movie }
        for w in ["show", "shows", "series", "tv", "episode", "episodes", "sitcom", "sitcoms"] { out[w] = .show }
        for w in ["music", "song", "songs", "album", "albums", "tune", "tunes", "track", "tracks"] { out[w] = .music }
        return out
    }()

    /// The request in `query`, or nil when it isn't one (a title, or words Signal doesn't know): then it's a plain search.
    static func parse(_ query: String, movies: [Movie], shows: [Show], tracks: [Track], currentYear: Int) -> AskIntent? {
        var q = query.lowercased().replacingOccurrences(of: "’", with: "'")
        q = q.replacingOccurrences(of: "[,.!?;:\"“”]", with: " ", options: .regularExpression).replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
        q = " " + q.trimmingCharacters(in: .whitespaces) + " "
        if q.trimmingCharacters(in: .whitespaces).isEmpty { return nil }
        var i = AskIntent()
        var found = false
        func take(_ pattern: String, _ use: ([String]) -> Void) {
            guard let re = try? NSRegularExpression(pattern: pattern), let m = re.firstMatch(in: q, range: NSRange(q.startIndex..., in: q)), let whole = Range(m.range, in: q) else { return }
            use((0..<m.numberOfRanges).map { Range(m.range(at: $0), in: q).map { String(q[$0]) } ?? "" })
            found = true
            q.replaceSubrange(whole, with: " ")
        }
        take("(i |we )?(haven't|havent|have not|never|not)( yet)? (seen|watched|started)( yet| before)?") { _ in i.unwatched = true }
        take("\\b(unwatched|unseen|new to me)\\b") { _ in i.unwatched = true }
        func minutes(_ g: [String]) -> Int {
            let n = ["an": 1, "a": 1, "one": 1, "two": 2, "three": 3, "half an": 0.5][g[2]] ?? Double(g[2]) ?? 0
            return Int(min(g[3].hasPrefix("h") ? n * 60 : n, 100_000))
        }
        let amount = "(half an|an|a|one|two|three|\\d+(?:\\.\\d+)?) ?(hours?|hrs?|h|minutes?|mins?|m)\\b"
        take("(under|less than|shorter than|below|at most|max|up to|within) " + amount) { i.maxMinutes = minutes($0) }
        take("(over|more than|longer than|above|at least) " + amount) { i.minMinutes = minutes($0) }
        take("\\b(short|quick)\\b") { _ in i.short = true }
        take("\\b(long|epic)\\b") { _ in i.long = true }
        take("\\b(19|20)(\\d)0'?s\\b") { let d = Int($0[1] + $0[2] + "0")!; i.years = d...d + 9 }
        if i.years == nil { take("(?<= )'?(\\d)0'?s\\b") { let n = Int($0[1])! * 10, d = n >= 30 ? 1900 + n : 2000 + n; i.years = d...d + 9 } }
        if i.years == nil {
            take("\\b(before|after|since|from|in) ((?:19|20)\\d\\d)\\b") {
                let y = Int($0[2])!
                i.years = switch $0[1] { case "before": 1880...y - 1; case "after": y + 1...9999; case "since": y...9999; default: y...y }
            }
        }
        if i.years == nil { take("\\b(old|older|classic|classics|vintage)\\b") { _ in i.years = 1880...currentYear - 30 } }
        if i.years == nil { take("\\b(new|newest|latest|recent|recently added)\\b") { _ in i.newest = true } }
        take("\\b(best|great|top rated|highly rated|top|favou?rite|good)\\b") { _ in i.best = true }

        // What kind of thing. "show me" is not a TV show; "a show" is.
        q = q.replacingOccurrences(of: " show me ", with: " ")
        let words = q.split(separator: " ").map(String.init).filter { w in
            guard let k = kindWords[w] else { return true }
            i.kinds.insert(k); found = true
            return false
        }
        let onlyMusic = i.kinds == [.music]

        // Genres: the library's own names first ("dream pop"), then moods.
        var names = Set<String>()
        if !onlyMusic { for m in movies { names.formUnion(m.genres ?? []) }; for s in shows { names.formUnion(s.genres ?? []) } }
        if onlyMusic || i.kinds.isEmpty { for t in tracks { names.formUnion(t.genres ?? []) } }
        let own = Set(names.map { $0.lowercased().trimmingCharacters(in: .whitespaces) }).filter { $0.count > 2 }.sorted { ($1.count, $0) < ($0.count, $1) }
        let moods = onlyMusic ? musicMoods : videoMoods
        var rest = " " + words.joined(separator: " ") + " "
        for g in own where moods[g] == nil && rest.contains(" \(g) ") { i.genres.append([g]); rest = rest.replacingOccurrences(of: " \(g) ", with: " ") }
        let left = rest.split(separator: " ").map(String.init).filter { w in
            guard let g = moods[w] ?? (i.kinds.isEmpty ? musicMoods[w] : nil) else { return !filler.contains(w) }
            if !i.genres.contains(g) { i.genres.append(g) }
            return false
        }.joined(separator: " ")
        if !i.genres.isEmpty { found = true }

        // Whatever is left must be a person, or this wasn't a request.
        guard found else { return nil }
        if !left.isEmpty {
            guard left.count >= 4 else { return nil }
            func isThem(_ p: String) -> Bool { (" " + p.lowercased() + " ").contains(" \(left) ") }
            i.person = movies.lazy.flatMap { ($0.cast ?? []) + [$0.director].compactMap { $0 } }.first(where: isThem)
                ?? shows.lazy.flatMap { $0.cast ?? [] }.first(where: isThem) ?? tracks.lazy.compactMap(\.artist).first(where: isThem)
            if i.person == nil { return nil }
        }
        return i
    }

    static func run(_ i: AskIntent, movies: [Movie], shows: [Show], tracks: [Track], limit: Int = 30) -> AskResults {
        let person = i.person?.lowercased()
        func fits(_ genres: [String]?) -> Bool {
            if i.genres.isEmpty { return true }
            let own = (genres ?? []).map { $0.lowercased().trimmingCharacters(in: .whitespaces) }
            return i.genres.allSatisfy { any in own.contains { any.contains($0) } }
        }
        func length(_ min: Int, short: Int, long: Int) -> Bool {
            (!i.short || (1...short).contains(min)) && (!i.long || min >= long) && (i.maxMinutes.map { min >= 1 && min <= $0 } ?? true) && (i.minMinutes.map { min >= $0 } ?? true)
        }
        func from(_ year: Int?) -> Bool { i.years?.contains(year ?? 0) ?? true }
        func has(_ people: [String?]) -> Bool { person == nil || people.contains { $0?.lowercased() == person } }

        var r = AskResults()
        if i.kinds.isEmpty || i.kinds.contains(.movie) {
            r.movies = movies.filter { m in fits(m.genres) && from(m.year) && length(Int((m.durationMs ?? 0) / 60_000), short: 100, long: 140) && has((m.cast ?? []) + [m.director]) && (!i.unwatched || m.untouched) }
        }
        if i.kinds.isEmpty || i.kinds.contains(.show) {
            r.shows = shows.filter { s in
                // A show's length is a typical episode.
                let lengths = s.episodes.map { Int(($0.durationMs ?? 0) / 60_000) }.filter { $0 > 0 }.sorted()
                return fits(s.genres) && from(s.year) && length(lengths.isEmpty ? 0 : lengths[lengths.count / 2], short: 32, long: 55) && has(s.cast ?? []) && (!i.unwatched || s.untouched)
            }
        }
        if i.kinds.contains(.music) || (i.kinds.isEmpty && (!i.genres.isEmpty || person != nil) && r.movies.isEmpty && r.shows.isEmpty && !i.unwatched) {
            r.songs = tracks.filter { t in
                let ms = t.durationMs ?? 0
                return fits(t.genres) && from(t.year) && has([t.artist]) && (!i.short || (ms > 0 && ms <= 150_000)) && (!i.long || ms >= 360_000)
                    && (i.maxMinutes.map { ms <= Double($0) * 60_000 } ?? true) && (i.minMinutes.map { ms >= Double($0) * 60_000 } ?? true)
            }
        }
        // Things you haven't seen first, then the best rated; "new" sorts by date instead.
        func order<T>(_ all: [T], added: (T) -> Double, rating: (T) -> Double, seen: (T) -> Bool) -> [T] {
            Array(all.map { (item: $0, seen: !i.newest && !i.best && seen($0) ? 1.0 : 0, by: i.newest ? added($0) : rating($0)) }
                .sorted { ($0.seen, -$0.by) < ($1.seen, -$1.by) }.prefix(limit).map(\.item))
        }
        r.movies = order(r.movies, added: { $0.addedAt ?? 0 }, rating: { $0.rating ?? 0 }, seen: { $0.watched == true })
        r.shows = order(r.shows, added: \.addedAt, rating: { $0.rating ?? 0 }, seen: { $0.episodes.contains { $0.watched == true } })
        if i.newest { r.songs.sort { ($0.addedAt ?? 0) > ($1.addedAt ?? 0) } }
        r.songs = Array(r.songs.prefix(limit * 2))
        return r
    }

    /// "Comedy · short · not seen yet": how Signal understood the request.
    static func describe(_ i: AskIntent) -> String {
        var out: [String] = []
        if i.kinds.count == 1 { out.append(i.kinds.contains(.movie) ? "Movies" : i.kinds.contains(.show) ? "Shows" : "Music") }
        if !i.genres.isEmpty { out.append(i.genres.map { $0[0].prefix(1).uppercased() + $0[0].dropFirst() }.joined(separator: " + ")) }
        if i.short { out.append("short") }
        if i.long { out.append("long") }
        if let m = i.maxMinutes { out.append("under \(m) min") }
        if let m = i.minMinutes { out.append("over \(m) min") }
        if let y = i.years { out.append(y.lowerBound <= 1880 ? "before \(y.upperBound + 1)" : y.upperBound >= 9999 ? "since \(y.lowerBound)" : y.count == 1 ? "\(y.lowerBound)" : "\(y.lowerBound)–\(y.upperBound)") }
        if let p = i.person { out.append(p) }
        if i.unwatched { out.append("not seen yet") }
        if i.best { out.append("best rated") }
        if i.newest { out.append("newest") }
        return out.joined(separator: " · ")
    }
}

extension Movie { var untouched: Bool { all.allSatisfy { $0.watched != true && ($0.viewOffsetMs ?? 0) == 0 } } }
extension Show { var untouched: Bool { !episodes.contains { $0.watched == true || ($0.viewOffsetMs ?? 0) > 0 } } }

/// One card in Discover: a movie or a show you own and have never started.
enum Pick: Identifiable {
    case movie(Movie), show(Show)
    var id: String { switch self { case .movie(let m): m.id; case .show(let s): s.id } }
    var title: String { switch self { case .movie(let m): m.title; case .show(let s): s.title } }
    var poster: String? { switch self { case .movie(let m): m.posterUrl; case .show(let s): s.posterUrl } }
    var backdrop: String? { switch self { case .movie(let m): m.backdropUrl; case .show(let s): s.backdropUrl } }
    var synopsis: String? { switch self { case .movie(let m): m.synopsis; case .show(let s): s.synopsis } }
    var year: Int? { switch self { case .movie(let m): m.year; case .show(let s): s.year } }

    /// "Not tonight" hides a title for this long.
    static let skipSeconds = 20.0 * 3600

    /// Never-started titles in a shuffled order that stays the same for one `seed`; titles without artwork come last.
    static func all(movies: [Movie], shows: [Show], skipped: [String: Double], seed: Int, now: Double) -> [Pick] {
        func open(_ id: String) -> Bool { now - (skipped[id] ?? 0) >= skipSeconds }
        // FNV-1a: Swift's own hash changes each time the app starts.
        func place(_ id: String) -> UInt64 { "\(seed)|\(id)".utf8.reduce(0xcbf2_9ce4_8422_2325) { ($0 ^ UInt64($1)) &* 0x100_0000_01b3 } }
        let picks = movies.filter { $0.untouched && open($0.id) }.map(Pick.movie) + shows.filter { !$0.episodes.isEmpty && $0.untouched && open($0.id) }.map(Pick.show)
        return picks.map { (pick: $0, bare: $0.poster == nil && $0.backdrop == nil ? 1 : 0, place: place($0.id)) }
            .sorted { ($0.bare, $0.place) < ($1.bare, $1.place) }.map(\.pick)
    }
}
