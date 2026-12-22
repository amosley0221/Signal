package com.amosley.signal.core

/** What "something short and funny I haven't seen" means. Everything is worked out on the phone, no online service. */
data class AskIntent(
    val kinds: Set<Kind> = emptySet(),
    /** Each entry is one thing asked for ("funny"), as the genre names that satisfy it. All entries must match. */
    val genres: List<Set<String>> = emptyList(),
    val short: Boolean = false,
    val long: Boolean = false,
    val maxMinutes: Int? = null,
    val minMinutes: Int? = null,
    val years: IntRange? = null,
    val unwatched: Boolean = false,
    val best: Boolean = false,
    val newest: Boolean = false,
    val person: String? = null,
) {
    enum class Kind { MOVIE, SHOW, MUSIC }
}

data class AskResults(val movies: List<Movie> = emptyList(), val shows: List<Show> = emptyList(), val songs: List<Track> = emptyList()) {
    val total: Int get() = movies.size + shows.size + songs.size
}

object Ask {
    val EXAMPLES = listOf("Something short and funny", "Scary, under 2 hours", "80s movies I haven't seen", "A good drama series", "Chill music")

    private val VIDEO_MOODS: Map<String, Set<String>> = buildMap {
        fun put(words: String, vararg genres: String) = words.split(',').forEach { put(it, genres.toSet()) }
        put("funny,comedy,comedies,hilarious,silly,lighthearted", "comedy")
        put("scary,horror,creepy,spooky,terrifying,frightening", "horror")
        put("sad,emotional,moving,serious,drama,dramas,dramatic", "drama")
        put("romantic,romance,love", "romance")
        put("action,exciting,explosive", "action", "action & adventure")
        put("adventure,adventurous", "adventure", "action & adventure")
        put("tense,thriller,thrillers,suspense,suspenseful,gripping", "thriller", "suspense")
        put("sci-fi,scifi,space,futuristic", "science fiction", "sci-fi", "sci-fi & fantasy")
        put("fantasy,magical", "fantasy", "sci-fi & fantasy")
        put("animated,animation,cartoon,cartoons", "animation")
        put("family,kids,children", "family", "kids", "children")
        put("mystery,mysteries,mysterious,detective,whodunit", "mystery")
        put("crime,gangster,heist", "crime")
        put("documentary,documentaries,docs,factual", "documentary")
        put("war", "war", "war & politics")
        put("western,westerns,cowboy", "western")
        put("historical,history", "history")
        put("musical,musicals", "musical", "music")
    }
    private val MUSIC_MOODS: Map<String, Set<String>> = buildMap {
        fun put(words: String, vararg genres: String) = words.split(',').forEach { put(it, genres.toSet()) }
        put("chill,calm,relaxing,relaxed,mellow,quiet,sleepy,soft", "chill", "ambient", "lo-fi", "lofi", "downtempo", "dream pop", "acoustic", "jazz", "soul", "folk", "new age", "classical", "bossa nova")
        put("upbeat,party,dance,energetic,workout,happy,hype", "dance", "electronic", "house", "edm", "pop", "disco", "techno", "funk", "hip-hop", "hip hop", "reggaeton", "synthwave")
        put("sad,emotional,heartbreak", "blues", "ballad", "soul", "singer-songwriter", "emo", "indie folk")
        put("romantic,love", "r&b", "soul", "ballad", "bolero", "bachata")
        put("heavy,loud,angry", "metal", "hard rock", "punk", "hardcore", "industrial")
    }

    private val FILLER = ("something,anything,some,a,an,the,and,or,but,to,watch,watching,see,play,listen,hear,me,i,im,i'm,for,tonight,now,today,that,that's,thats,is,it,its,it's,with,of,in,on,my," +
        "mood,want,wanna,find,show,give,any,please,really,very,pretty,kind,sort,from,about,like,feel,feeling,what,should,have,has,one,ones,stuff,thing,things,not,too,made,by,starring,library,got,do,can,you,signal,which,are,were,was,be,quick,time,good").split(',').toSet()
    private val MOVIE_WORDS = setOf("movie", "movies", "film", "films")
    private val SHOW_WORDS = setOf("shows", "series", "tv", "episode", "episodes", "sitcom", "sitcoms")
    private val MUSIC_WORDS = setOf("music", "song", "songs", "album", "albums", "tune", "tunes", "track", "tracks")

    /** The request in [query], or null when it isn't one (a title, or words Signal doesn't know): then it's a plain search. */
    fun parse(query: String, movies: List<Movie>, shows: List<Show>, tracks: List<Track>, currentYear: Int): AskIntent? {
        var q = " " + query.lowercase().replace('’', '\'').replace(Regex("[,.!?;:\"“”]"), " ").replace(Regex("\\s+"), " ").trim() + " "
        if (q.isBlank()) return null
        var i = AskIntent()
        var found = false
        fun take(re: String, use: (MatchResult) -> Unit) {
            val m = Regex(re).find(q) ?: return
            use(m); found = true
            q = q.replaceRange(m.range, " ")
        }
        // Not yet seen
        take("(i |we )?(haven't|havent|have not|never|not)( yet)? (seen|watched|started)( yet| before)?") { i = i.copy(unwatched = true) }
        take("\\b(unwatched|unseen|new to me)\\b") { i = i.copy(unwatched = true) }
        // Length
        fun minutes(m: MatchResult): Int {
            val raw = m.groupValues[2]
            val n = when (raw) { "an", "a", "one" -> 1.0; "two" -> 2.0; "three" -> 3.0; "half an" -> 0.5; else -> raw.toDouble() }
            return (if (m.groupValues[3].startsWith("h")) n * 60 else n).toInt()
        }
        val amount = "(half an|an|a|one|two|three|\\d+(?:\\.\\d+)?) ?(hours?|hrs?|h|minutes?|mins?|m)\\b"
        take("(under|less than|shorter than|below|at most|max|up to|within) $amount") { i = i.copy(maxMinutes = minutes(it)) }
        take("(over|more than|longer than|above|at least) $amount") { i = i.copy(minMinutes = minutes(it)) }
        take("\\b(short|quick)\\b") { i = i.copy(short = true) }
        take("\\b(long|epic)\\b") { i = i.copy(long = true) }
        // Years
        take("\\b(19|20)(\\d)0'?s\\b") { val d = (it.groupValues[1] + it.groupValues[2] + "0").toInt(); i = i.copy(years = d..d + 9) }
        if (i.years == null) take("(?<= )'?(\\d)0'?s\\b") { val n = it.groupValues[1].toInt() * 10; val d = if (n >= 30) 1900 + n else 2000 + n; i = i.copy(years = d..d + 9) }
        if (i.years == null) take("\\b(before|after|since|from|in) ((?:19|20)\\d\\d)\\b") {
            val y = it.groupValues[2].toInt()
            i = i.copy(years = when (it.groupValues[1]) { "before" -> 1880 until y; "after" -> y + 1..9999; "since" -> y..9999; else -> y..y })
        }
        if (i.years == null) take("\\b(old|older|classic|classics|vintage)\\b") { i = i.copy(years = 1880..currentYear - 30) }
        if (i.years == null) take("\\b(new|newest|latest|recent|recently added)\\b") { i = i.copy(newest = true) }
        take("\\b(best|great|top rated|highly rated|top|favou?rite|good)\\b") { i = i.copy(best = true) }

        // What kind of thing. "show me" is not a TV show; "a show" is.
        q = q.replace(" show me ", " ")
        val words = q.trim().split(' ').filter { it.isNotEmpty() }.toMutableList()
        val kinds = mutableSetOf<AskIntent.Kind>()
        val it = words.listIterator()
        while (it.hasNext()) when (it.next()) {
            in MOVIE_WORDS -> { kinds += AskIntent.Kind.MOVIE; it.remove() }
            in SHOW_WORDS, "show" -> { kinds += AskIntent.Kind.SHOW; it.remove() }
            in MUSIC_WORDS -> { kinds += AskIntent.Kind.MUSIC; it.remove() }
        }
        if (kinds.isNotEmpty()) found = true
        val onlyMusic = kinds == setOf(AskIntent.Kind.MUSIC)

        // Genres: the library's own names first ("dream pop"), then moods.
        val own = (if (onlyMusic) tracks.flatMap { t -> t.genres } else if (kinds.isEmpty()) movies.flatMap { m -> m.genres } + shows.flatMap { s -> s.genres } + tracks.flatMap { t -> t.genres }
            else movies.flatMap { m -> m.genres } + shows.flatMap { s -> s.genres }).map { g -> g.lowercase().trim() }.filter { g -> g.length > 2 }.distinct().sortedByDescending { g -> g.length }
        var rest = " " + words.joinToString(" ") + " "
        val genres = mutableListOf<Set<String>>()
        val moods = if (onlyMusic) MUSIC_MOODS else VIDEO_MOODS
        own.forEach { g -> if (" $g " in rest && g !in moods) { genres += setOf(g); rest = rest.replace(" $g ", " ") } }
        rest = rest.trim().split(' ').filter { w ->
            val g = moods[w] ?: if (kinds.isEmpty()) MUSIC_MOODS[w] else null
            if (g != null) { if (g !in genres) genres += g; false } else true
        }.joinToString(" ")
        if (genres.isNotEmpty()) found = true

        // Whatever is left must be a person, or this wasn't a request.
        val left = rest.split(' ').filter { w -> w.isNotEmpty() && w !in FILLER }.joinToString(" ")
        var person: String? = null
        if (left.isNotEmpty()) {
            if (!found || left.length < 4) return null
            val people = movies.asSequence().flatMap { m -> m.cast.asSequence() + listOfNotNull(m.director) } + shows.asSequence().flatMap { s -> s.cast.asSequence() } + tracks.asSequence().mapNotNull { t -> t.artist }
            person = people.firstOrNull { p -> (" " + p.lowercase() + " ").contains(" $left ") } ?: return null
        }
        if (!found) return null
        return i.copy(kinds = kinds, genres = genres, person = person)
    }

    private fun hasAll(own: List<String>, wanted: List<Set<String>>): Boolean {
        val g = own.map { it.lowercase().trim() }
        return wanted.all { any -> g.any { it in any } }
    }

    fun run(i: AskIntent, movies: List<Movie>, shows: List<Show>, tracks: List<Track>, limit: Int = 30): AskResults {
        val person = i.person?.lowercase()
        val m = if (i.kinds.isEmpty() || AskIntent.Kind.MOVIE in i.kinds) movies.filter { mv ->
            val min = mv.durationMs / 60_000
            hasAll(mv.genres, i.genres) && (!i.unwatched || (!mv.watched && mv.viewOffsetMs == 0L)) &&
                (!i.short || min in 1..100) && (!i.long || min >= 140) &&
                (i.maxMinutes == null || min in 1..i.maxMinutes) && (i.minMinutes == null || min >= i.minMinutes) &&
                (i.years == null || (mv.year ?: 0) in i.years) &&
                (person == null || mv.director?.lowercase() == person || mv.cast.any { it.lowercase() == person })
        } else emptyList()
        val s = if (i.kinds.isEmpty() || AskIntent.Kind.SHOW in i.kinds) shows.filter { sh ->
            val eps = sh.allEpisodes
            // A show's length is a typical episode.
            val min = eps.map { it.durationMs / 60_000 }.filter { it > 0 }.sorted().let { if (it.isEmpty()) 0 else it[it.size / 2] }
            hasAll(sh.genres, i.genres) && (!i.unwatched || eps.none { it.watched || it.viewOffsetMs > 0 }) &&
                (!i.short || min in 1..32) && (!i.long || min >= 55) &&
                (i.maxMinutes == null || min in 1..i.maxMinutes) && (i.minMinutes == null || min >= i.minMinutes) &&
                (i.years == null || (sh.year ?: 0) in i.years) && (person == null || sh.cast.any { it.lowercase() == person })
        } else emptyList()
        val wantsMusic = AskIntent.Kind.MUSIC in i.kinds || (i.kinds.isEmpty() && (i.genres.isNotEmpty() || person != null) && m.isEmpty() && s.isEmpty() && !i.unwatched)
        val t = if (wantsMusic) tracks.filter { tr ->
            hasAll(tr.genres, i.genres) && (i.years == null || (tr.year ?: 0) in i.years) && (person == null || tr.artist?.lowercase() == person) &&
                (!i.short || tr.durationMs in 1..150_000) && (!i.long || tr.durationMs >= 360_000) &&
                (i.maxMinutes == null || tr.durationMs <= i.maxMinutes * 60_000L) && (i.minMinutes == null || tr.durationMs >= i.minMinutes * 60_000L)
        } else emptyList()
        // Things you haven't seen first, then the best rated; "new" sorts by date instead.
        val mo = if (i.newest) compareByDescending<Movie> { it.addedAt } else if (i.best) compareByDescending { it.rating ?: 0.0 } else compareBy<Movie> { it.watched }.thenByDescending { it.rating ?: 0.0 }
        val so = if (i.newest) compareByDescending<Show> { it.addedAt } else if (i.best) compareByDescending { it.rating ?: 0.0 } else compareBy<Show> { sh -> sh.allEpisodes.any { it.watched } }.thenByDescending { it.rating ?: 0.0 }
        val to = if (i.newest) t.sortedByDescending { it.addedAt } else t
        return AskResults(m.sortedWith(mo).take(limit), s.sortedWith(so).take(limit), to.take(limit * 2))
    }

    /** "Comedy · under 100 min · not seen yet": how Signal understood the request. */
    fun describe(i: AskIntent): String = listOfNotNull(
        when (i.kinds.singleOrNull()) { AskIntent.Kind.MOVIE -> "Movies"; AskIntent.Kind.SHOW -> "Shows"; AskIntent.Kind.MUSIC -> "Music"; null -> null },
        i.genres.takeIf { it.isNotEmpty() }?.joinToString(" + ") { g -> g.first().replaceFirstChar(Char::uppercase) },
        if (i.short) "short" else null, if (i.long) "long" else null,
        i.maxMinutes?.let { "under $it min" }, i.minMinutes?.let { "over $it min" },
        i.years?.let { if (it.first <= 1880) "before ${it.last + 1}" else if (it.last >= 9999) "since ${it.first}" else if (it.first == it.last) "${it.first}" else "${it.first}–${it.last}" },
        i.person, if (i.unwatched) "not seen yet" else null, if (i.best) "best rated" else null, if (i.newest) "newest" else null,
    ).joinToString(" · ")
}
