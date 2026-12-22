package com.amosley.signal.core

import org.junit.Assert.*
import org.junit.Test

class AskTest {
    private fun mv(t: String, y: Int, min: Int, vararg g: String, seen: Boolean = false, r: Double = 7.0, cast: List<String> = emptyList()) =
        Movie(t, title = t, year = y, durationMs = min * 60_000L, genres = g.toList(), watched = seen, rating = r, cast = cast)
    private val movies = listOf(
        mv("Short Laugh", 2016, 80, "Comedy"), mv("Long Laugh", 2005, 150, "Comedy", cast = listOf("Mara Quill")), mv("Night Cellar", 1987, 97, "Horror", seen = true),
        mv("Attic", 1984, 110, "Horror", r = 8.0), mv("Star Dust", 2022, 130, "Science Fiction", "Drama"))
    private val shows = listOf(Show("s", "Ward", 2021, listOf("Comedy"), seasons = listOf(Season(1, listOf(Episode("e", 1, 1, "x", durationMs = 22 * 60_000L))))),
        Show("d", "Harbor", 2019, listOf("Drama"), seasons = listOf(Season(1, listOf(Episode("e2", 1, 1, "x", durationMs = 58 * 60_000L))))))
    private val tracks = listOf(Track("t1", title = "A", artist = "Glass Orchard", genres = listOf("Dream Pop"), year = 2020), Track("t2", title = "B", genres = listOf("Metal"), year = 1985))
    private fun ask(q: String) = Ask.parse(q, movies, shows, tracks, 2026)?.let { Ask.run(it, movies, shows, tracks) }

    @Test fun shortAndFunny() { val r = ask("Something short and funny")!!; assertEquals(listOf("Short Laugh"), r.movies.map { it.title }); assertEquals(listOf("Ward"), r.shows.map { it.title }); assertTrue(r.songs.isEmpty()) }
    @Test fun lengthLimit() { assertEquals(setOf("Attic", "Night Cellar"), ask("Scary, under 2 hours")!!.movies.map { it.title }.toSet()); assertEquals(listOf("Night Cellar"), ask("horror less than 100 minutes")!!.movies.map { it.title }) }
    @Test fun decadeUnseen() = assertEquals(listOf("Attic"), ask("80s movies I haven't seen")!!.movies.map { it.title })
    @Test fun goodDramaSeries() { val r = ask("A good drama series")!!; assertEquals(listOf("Harbor"), r.shows.map { it.title }); assertTrue(r.movies.isEmpty()) }
    @Test fun music() { assertEquals(listOf("t1"), ask("Chill music")!!.songs.map { it.id }); assertEquals(listOf("t1"), ask("dream pop")!!.songs.map { it.id }); assertEquals(listOf("t2"), ask("80s songs")!!.songs.map { it.id }) }
    @Test fun person() = assertEquals(listOf("Long Laugh"), ask("movies with Mara Quill")!!.movies.map { it.title })
    @Test fun showMeIsNotTv() = assertEquals(1, ask("show me sci-fi movies")!!.movies.size)
    @Test fun titlesStayPlainSearches() { assertNull(ask("Night Cellar")); assertNull(ask("harbor")); assertNull(ask("short laugh")); assertNull(ask("")); assertNull(ask("the")); assertNull(ask("love story")) }
    @Test fun everyExampleIsUnderstood() = Ask.EXAMPLES.forEach { assertNotNull(it, Ask.parse(it, movies, shows, tracks, 2026)) }

    @Test fun discoverSkipsSeenStartedAndNotTonight() {
        val now = 1_000_000_000_000L
        val all = Discover.picks(movies, shows, emptyMap(), 1, now).map { it.id }
        assertFalse("Night Cellar" in all); assertEquals(6, all.size)
        assertEquals(all, Discover.picks(movies, shows, emptyMap(), 1, now).map { it.id })
        val sk = Discover.skip(emptyMap(), "Attic", now)
        assertFalse(Discover.picks(movies, shows, sk, 1, now + 1000).any { it.id == "Attic" })
        assertTrue(Discover.picks(movies, shows, sk, 1, now + Discover.SKIP_MS).any { it.id == "Attic" })
    }
    @Test fun tint() {
        assertEquals(0f, ArtTint.of(IntArray(50) { 0xFF888888.toInt() })!!.second)
        assertEquals(225f, ArtTint.of(IntArray(50) { if (it < 30) 0xFF2040C0.toInt() else 0xFFEEEEEE.toInt() })!!.first, 15f)
    }
}
