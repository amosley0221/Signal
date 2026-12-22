package com.amosley.signal.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.em
import com.amosley.signal.core.Fmt
import com.amosley.signal.core.WatchItem
import com.amosley.signal.core.Watching
import com.amosley.signal.ui.Ctx
import com.amosley.signal.ui.MusicTab
import com.amosley.signal.ui.Screen
import com.amosley.signal.ui.Section
import com.amosley.signal.ui.VideoKind
import com.amosley.signal.ui.components.Art
import com.amosley.signal.ui.theme.C
import com.amosley.signal.ui.theme.Shapes
import com.amosley.signal.ui.theme.T

private const val WEEK_MS = 7L * 24 * 3600_000

/** "Tuesday evening" under the Home title. */
private fun partOfDay(): String {
    val cal = java.util.Calendar.getInstance()
    val day = cal.getDisplayName(java.util.Calendar.DAY_OF_WEEK, java.util.Calendar.LONG, java.util.Locale.getDefault()) ?: ""
    val part = when (cal.get(java.util.Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "morning"
        in 12..16 -> "afternoon"
        in 17..21 -> "evening"
        else -> "night"
    }
    return "$day $part"
}

/** Home: a grid of tiles (continue watching, what's playing, what's new, what's on this device), then rows. */
fun LazyListScope.homeTiles(c: Ctx) {
    item(key = "home-head") { HomeHeader(c) }
    val cont = Watching.continueWatching(c.lib.movies, c.lib.shows, c.lib.plexContinue, mine = c.lib.watchedInSignal)
    val next = Watching.upNext(c.lib.shows, c.lib.plexContinue, mine = c.lib.watchedInSignal)
    val hero = cont.firstOrNull() ?: next.firstOrNull()
    // The whole unfolded screen: the big tile with the two small ones stacked beside it.
    val wide = c.unfolded && c.st.screen is Screen.Library && !c.st.nowPlayingPane
    if (hero != null && wide) item(key = "home-wide") {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).height(340.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ContinueTile(c, hero, resuming = hero in cont, Modifier.weight(1.8f).fillMaxHeight())
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PlayingTile(c, Modifier.weight(1f).fillMaxWidth())
                NewTile(c, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
    if (hero != null && !wide) item(key = "home-hero") {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { ContinueTile(c, hero, resuming = hero in cont, Modifier.fillMaxWidth().aspectRatio(16f / 11f)) }
    }
    if (hero == null || !wide) item(key = "home-pair") {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).height(170.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PlayingTile(c, Modifier.weight(1f).fillMaxHeight())
            NewTile(c, Modifier.weight(1f).fillMaxHeight())
        }
    }
    item(key = "home-device") { Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { DeviceTile(c) } }
    val moreCont = cont.drop(if (hero in cont) 1 else 0)
    if (moreCont.isNotEmpty()) item(key = "home-cont") { WatchRow(c, "Continue watching", moreCont) }
    val moreNext = next.filter { it != hero }
    if (moreNext.isNotEmpty()) item(key = "home-next") { WatchRow(c, "Up next", moreNext) }
    val saved = c.settings.watchlist.mapNotNull { id ->
        c.lib.movie(id)?.let { com.amosley.signal.core.DiscoverItem(movie = it) } ?: c.lib.shows.firstOrNull { it.id == id }?.let { com.amosley.signal.core.DiscoverItem(show = it) }
    }
    if (saved.isNotEmpty()) item(key = "home-saved") { SavedRow(c, saved) }
    val recent = Watching.recentMovies(c.lib.movies)
    if (recent.isNotEmpty()) item(key = "home-recent") {
        MovieRow(c, "Recently added movies", recent) { c.st.goSection(Section.MOVIES) }
    }
}

@Composable
private fun HomeHeader(c: Ctx) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(partOfDay(), style = T.ui(13.sp, 500), color = C.Muted)
                Text("What's on?", style = T.ui(34.sp, 700, (-0.03).em), color = C.Fg)
            }
            // Unfolded, Settings is in the icon bar.
            if (!c.unfolded) Box(
                Modifier.size(42.dp).clip(CircleShape).background(C.Card).clickable { c.st.push(Screen.Settings) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Settings, "Settings", tint = C.Fg, modifier = Modifier.size(20.dp)) }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth().height(50.dp).clip(Shapes.pill).background(C.Card).clickable { c.st.push(Screen.Search) }
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, null, tint = C.Muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Ask Signal: something short and funny", style = T.ui(15.sp, 500), color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The big tile: the movie or episode you were in the middle of (or the next episode). */
@Composable
private fun ContinueTile(c: Ctx, w: WatchItem, resuming: Boolean, modifier: Modifier) {
    val ep = w.episode
    val show = w.show
    val mv = w.movie
    val art: Any? = when {
        ep != null -> (show?.backdropUrl ?: ep.thumbUrl)?.let { c.repo.remoteUrl(it) }
        else -> (mv?.backdropUrl ?: mv?.posterUrl)?.let { c.repo.remoteUrl(it) }
    }
    val title = show?.title ?: mv?.title ?: ""
    val left = (w.durationMs - w.offsetMs).coerceAtLeast(0)
    val sub = buildString {
        if (ep != null) append("S${ep.season} · E${ep.episode} · ")
        if (resuming && w.offsetMs > 0) append("${Fmt.runtime(left)} left") else append(ep?.title ?: mv?.year?.toString() ?: "")
    }
    Box(
        modifier.clip(Shapes.tile).clickable {
            if (ep != null) c.st.push(Screen.Video(ep.id, VideoKind.EPISODE, show?.id)) else if (mv != null) c.st.push(Screen.Video(mv.id, VideoKind.MOVIE))
        },
    ) {
        Art(title + (ep?.id ?: ""), art, Modifier.fillMaxSize(), shape = androidx.compose.ui.graphics.RectangleShape)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))
        Box(
            Modifier.align(Alignment.TopStart).padding(14.dp).clip(Shapes.pill).background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) { Text(if (resuming) "Continue" else "Up next", style = T.ui(12.sp, 600), color = Color.White) }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(title, style = T.ui(24.sp, 700, (-0.02).em), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(sub, style = T.ui(13.sp, 500), color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (resuming && w.progress > 0f) {
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth(0.8f).height(4.dp).clip(Shapes.pill).background(Color.White.copy(alpha = 0.25f))) {
                        Box(Modifier.fillMaxWidth(w.progress).fillMaxHeight().clip(Shapes.pill).background(C.Amber))
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.size(54.dp).clip(CircleShape).background(C.Amber), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, "Play", tint = C.OnAmber, modifier = Modifier.size(30.dp))
            }
        }
    }
}

/** Movies and shows saved for later (Discover, or the bookmark on their page). */
@Composable
private fun SavedRow(c: Ctx, items: List<com.amosley.signal.core.DiscoverItem>) {
    val w = if (c.unfolded) 150.dp else 112.dp
    Column(Modifier.padding(top = 14.dp)) {
        com.amosley.signal.ui.components.Mono("Saved for later", color = C.Muted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(items.size, key = { items[it].id }) { n ->
                val it = items[n]
                Column(Modifier.width(w).clickable {
                    if (it.movie != null) c.st.push(Screen.MoviePage(it.id)) else { c.st.season = null; c.st.push(Screen.ShowPage(it.id)) }
                }) {
                    Art(it.title, (it.movie?.posterUrl ?: it.show?.posterUrl)?.let { u -> c.repo.remoteUrl(u) }, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                    Spacer(Modifier.height(6.dp))
                    Text(it.title, style = T.ui(12.5.sp, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text((it.movie?.year ?: it.show?.year)?.toString() ?: "", style = T.ui(11.5.sp), color = C.Muted, maxLines = 1)
                }
            }
        }
    }
}

/** Accent tile: the song that's playing, or shuffle everything. */
@Composable
private fun PlayingTile(c: Ctx, modifier: Modifier) {
    val t = c.player.current
    Column(
        modifier.clip(Shapes.tile).background(C.Amber).clickable {
            if (t != null) c.st.sheet = com.amosley.signal.ui.Sheet.NowPlaying else c.hub.shuffleAll(c.lib.tracks)
        }.padding(16.dp),
    ) {
        Text(if (t != null) (if (c.player.playing) "Playing" else "Paused") else "Music", style = T.ui(12.5.sp, 700), color = C.OnAmber.copy(alpha = 0.7f))
        Spacer(Modifier.weight(1f))
        if (t != null) {
            Text(t.title, style = T.ui(18.sp, 700, (-0.01).em), color = C.OnAmber, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(t.artist ?: "Unknown artist", style = T.ui(13.sp, 500), color = C.OnAmber.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Text("Shuffle all", style = T.ui(18.sp, 700, (-0.01).em), color = C.OnAmber)
            Text("${c.lib.tracks.size} songs", style = T.ui(13.sp, 500), color = C.OnAmber.copy(alpha = 0.7f))
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(C.OnAmber).clickable {
                if (t != null) c.hub.toggle() else c.hub.shuffleAll(c.lib.tracks)
            },
            contentAlignment = Alignment.Center,
        ) {
            val icon = when {
                t == null -> Icons.Filled.Shuffle
                c.player.playing -> Icons.Filled.Pause
                else -> Icons.Filled.PlayArrow
            }
            Icon(icon, "Play", tint = C.Amber, modifier = Modifier.size(22.dp))
        }
    }
}

/** How much arrived this week (songs, movies, episodes). */
@Composable
private fun NewTile(c: Ctx, modifier: Modifier) {
    val since = System.currentTimeMillis() - WEEK_MS
    val songs = c.lib.tracks.count { it.addedAt > since }
    val movies = c.lib.movies.count { it.addedAt > since }
    val episodes = c.lib.shows.sumOf { sh -> sh.seasons.sumOf { se -> se.episodes.count { it.addedAt > since } } }
    val total = songs + movies + episodes
    Column(
        modifier.clip(Shapes.tile).background(C.Card).clickable {
            c.st.goSection(Section.MUSIC); c.st.tab = MusicTab.RECENT
        }.padding(16.dp),
    ) {
        Text("New this week", style = T.ui(12.5.sp, 600), color = C.Muted)
        Spacer(Modifier.weight(1f))
        Text("$total", style = T.ui(44.sp, 700, (-0.04).em), color = C.Fg)
        val parts = listOfNotNull(
            songs.takeIf { it > 0 }?.let { "$it song${if (it != 1) "s" else ""}" },
            movies.takeIf { it > 0 }?.let { "$it movie${if (it != 1) "s" else ""}" },
            episodes.takeIf { it > 0 }?.let { "$it episode${if (it != 1) "s" else ""}" },
        )
        Text(if (parts.isEmpty()) "Nothing yet" else parts.joinToString(" · "), style = T.ui(12.5.sp, 500), color = C.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Everything in the library at a glance; each number opens its section. */
@Composable
private fun DeviceTile(c: Ctx) {
    val downloaded = c.dl.values.count { it is com.amosley.signal.data.DlState.Done }
    Column(Modifier.fillMaxWidth().clip(Shapes.tile).background(C.Card).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Your library", style = T.ui(12.5.sp, 600), color = C.Muted, modifier = Modifier.weight(1f))
            if (downloaded > 0) Text("$downloaded saved on this ${c.device}", style = T.ui(12.5.sp, 500), color = C.AmberText)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat(c.lib.tracks.size, "Songs", Modifier.weight(1f)) { c.st.goSection(Section.MUSIC); c.st.tab = MusicTab.SONGS }
            Stat(c.lib.movies.size, "Movies", Modifier.weight(1f)) { c.st.goSection(Section.MOVIES) }
            Stat(c.lib.shows.size, "Shows", Modifier.weight(1f)) { c.st.goSection(Section.TV) }
        }
    }
}

@Composable
private fun Stat(n: Int, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(Shapes.box).background(C.Badge).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text("%,d".format(n), style = T.ui(20.sp, 700, (-0.02).em), color = C.Fg, maxLines = 1)
        Text(label, style = T.ui(12.sp, 500), color = C.Muted)
    }
}
