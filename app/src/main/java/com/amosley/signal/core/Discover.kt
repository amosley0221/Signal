package com.amosley.signal.core

/** One card in Discover: a movie or a show you own and have never started. */
data class DiscoverItem(val movie: Movie? = null, val show: Show? = null) {
    val id: String get() = movie?.id ?: show!!.id
    val title: String get() = movie?.title ?: show!!.title
    val hasArt: Boolean get() = (movie?.posterUrl ?: movie?.backdropUrl ?: show?.posterUrl ?: show?.backdropUrl) != null
}

object Discover {
    /** "Not tonight" hides a title for this long. */
    const val SKIP_MS = 20L * 3600_000

    /** Never-started titles in a shuffled order that stays the same for one [seed]; titles without artwork come last. */
    fun picks(movies: List<Movie>, shows: List<Show>, skipped: Map<String, Long>, seed: Long, now: Long): List<DiscoverItem> {
        fun open(id: String) = now - (skipped[id] ?: 0) >= SKIP_MS
        val m = movies.filter { !it.watched && it.viewOffsetMs == 0L && it.versions.none { v -> v.watched || v.viewOffsetMs > 0 } && open(it.id) }.map { DiscoverItem(movie = it) }
        val s = shows.filter { sh -> sh.episodeCount > 0 && sh.allEpisodes.none { it.watched || it.viewOffsetMs > 0 } && open(sh.id) }.map { DiscoverItem(show = it) }
        return (m + s).sortedWith(compareByDescending<DiscoverItem> { it.hasArt }.thenBy { java.util.Random(it.id.hashCode() * 31L + seed).apply { nextInt() }.nextInt() })
    }

    fun skip(old: Map<String, Long>, id: String, now: Long): Map<String, Long> = old.filterValues { now - it < SKIP_MS } + (id to now)
}

/** The main colour of a cover, for tinting Now Playing. */
object ArtTint {
    /** Hue (0–360) and saturation (0–1) of ARGB [pixels], favouring vivid ones; a grey cover gives saturation 0. */
    fun of(pixels: IntArray): Pair<Float, Float>? {
        if (pixels.isEmpty()) return null
        val bins = DoubleArray(24)
        var satSum = 0.0; var total = 0.0
        val hue = FloatArray(1)
        pixels.forEach { p ->
            val r = (p shr 16 and 255) / 255f; val g = (p shr 8 and 255) / 255f; val b = (p and 255) / 255f
            val max = maxOf(r, g, b); val d = max - minOf(r, g, b)
            val s = if (max == 0f) 0f else d / max
            total++
            if (d < 0.06f || max < 0.12f) return@forEach
            hue[0] = 60f * when (max) { r -> ((g - b) / d + 6f) % 6f; g -> (b - r) / d + 2f; else -> (r - g) / d + 4f }
            bins[(hue[0] / 15f).toInt().coerceIn(0, 23)] += (s * max).toDouble()
            satSum += s
        }
        val best = bins.indices.maxBy { bins[it] + 0.5 * (bins[(it + 1) % 24] + bins[(it + 23) % 24]) }
        if (bins[best] == 0.0) return 0f to 0f
        return (best * 15f + 7.5f) to (satSum / total * 1.3).toFloat().coerceIn(0.12f, 0.7f)
    }
}
