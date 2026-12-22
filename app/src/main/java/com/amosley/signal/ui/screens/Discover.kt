package com.amosley.signal.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.amosley.signal.core.Discover
import com.amosley.signal.core.DiscoverItem
import com.amosley.signal.core.Fmt
import com.amosley.signal.ui.Ctx
import com.amosley.signal.ui.Screen
import com.amosley.signal.ui.Sheet
import com.amosley.signal.ui.VideoKind
import com.amosley.signal.ui.components.Art
import com.amosley.signal.ui.components.FilledBtn
import com.amosley.signal.ui.theme.C
import com.amosley.signal.ui.theme.Shapes
import com.amosley.signal.ui.theme.T
import kotlinx.coroutines.launch

/** Discover: swipe through your own movies and shows you've never started, one full-screen card at a time. */
@Composable
fun DiscoverScreen(c: Ctx) {
    val now = System.currentTimeMillis()
    val day = now / 86_400_000L
    val items = remember(c.lib.movies, c.lib.shows, c.settings.discoverSkips, c.st.discoverSeed, day) {
        Discover.picks(c.lib.movies, c.lib.shows, c.settings.discoverSkips, day + c.st.discoverSeed, now)
    }
    val scope = rememberCoroutineScope()
    // One extra page at the end: "that's everything".
    val pager = rememberPagerState { items.size + 1 }
    VerticalPager(pager, Modifier.fillMaxSize(), key = { items.getOrNull(it)?.id ?: "end" }) { page ->
        val item = items.getOrNull(page)
        Box(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp).clip(Shapes.tile)) {
            if (item == null) End(c, empty = items.isEmpty()) { c.st.discoverSeed++; scope.launch { pager.scrollToPage(0) } }
            else Card(c, item) {
                // Slide to the next card first, then drop this one from the list.
                scope.launch {
                    pager.animateScrollToPage(page + 1)
                    c.repo.updateSettings { s -> s.copy(discoverSkips = Discover.skip(s.discoverSkips, item.id, System.currentTimeMillis())) }
                }
            }
        }
    }
}

@Composable
private fun End(c: Ctx, empty: Boolean, again: () -> Unit) {
    val skipped = c.settings.discoverSkips.values.any { System.currentTimeMillis() - it < Discover.SKIP_MS }
    Column(Modifier.fillMaxSize().background(C.Card).padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (empty && !skipped) "Nothing waiting" else "That's everything", style = T.ui(26.sp, 700, (-0.02).em), color = C.Fg)
        Spacer(Modifier.height(8.dp))
        Text(
            if (empty && !skipped) "Movies and shows you haven't started will show up here." else "You've been through every movie and show you haven't started.",
            style = T.ui(15.sp, lineHeight = 21.sp), color = C.Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (!empty || skipped) {
            Spacer(Modifier.height(20.dp))
            FilledBtn(if (skipped) "Bring back \"Not tonight\"" else "Shuffle again", bg = C.Amber, fg = C.OnAmber) {
                c.repo.updateSettings { it.copy(discoverSkips = emptyMap()) }
                again()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Card(c: Ctx, item: DiscoverItem, notTonight: () -> Unit) {
    val context = LocalContext.current
    val mv = item.movie
    val sh = item.show
    val poster = mv?.posterUrl ?: sh?.posterUrl
    val backdrop = mv?.backdropUrl ?: sh?.backdropUrl
    val art = if (c.unfolded) backdrop ?: poster else poster ?: backdrop
    val first = sh?.allEpisodes?.minWithOrNull(compareBy({ if (it.season == 0) 999 else it.season }, { it.episode }))
    val play = {
        if (mv != null) c.st.push(Screen.Video(mv.id, VideoKind.MOVIE))
        else if (sh != null && first != null) c.st.push(Screen.Video(first.id, VideoKind.EPISODE, sh.id))
    }
    Art(item.title, art?.let { c.repo.remoteUrl(it) }, Modifier.fillMaxSize(), shape = RectangleShape)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 0.62f to Color.Black.copy(alpha = 0.6f), 1f to Color.Black.copy(alpha = 0.92f))))
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 20.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Column(Modifier.widthIn(max = 560.dp)) {
                    val facts = listOfNotNull(
                        if (mv != null) "Movie" else "Show",
                        (mv?.year ?: sh?.year)?.toString(),
                        mv?.durationMs?.takeIf { it > 0 }?.let { Fmt.runtime(it) } ?: sh?.let { "${it.seasons.size} season${if (it.seasons.size != 1) "s" else ""}" },
                        (mv?.rating ?: sh?.rating)?.let { "★ ${"%.1f".format(it)}" },
                        (mv?.genres ?: sh?.genres)?.firstOrNull(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        facts.forEach { f ->
                            Box(Modifier.clip(Shapes.pill).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 10.dp, vertical = 5.dp)) {
                                Text(f, style = T.ui(12.sp, 600), color = Color.White, maxLines = 1)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(item.title, style = T.ui(34.sp, 700, (-0.03).em, lineHeight = 37.sp), color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    (mv?.synopsis ?: sh?.synopsis)?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, style = T.ui(14.sp, lineHeight = 20.sp), color = Color.White.copy(alpha = 0.8f), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledBtn("Play", icon = Icons.Filled.PlayArrow, bg = C.Amber, fg = C.OnAmber, onClick = play)
                        FilledBtn("Not tonight", bg = Color.White.copy(alpha = 0.18f), fg = Color.White, onClick = notTonight)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                val saved = item.id in c.settings.watchlist
                Side(if (saved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, if (saved) "Saved" else "Save", on = saved) { toggleSaved(c, item.id, item.title) }
                Side(Icons.Filled.SmartDisplay, "Trailer") {
                    val q = Uri.encode(listOfNotNull(item.title, (mv?.year ?: sh?.year)?.toString(), "trailer").joinToString(" "))
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$q")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { c.toast("No app can open YouTube") }
                }
                // Opens the player with the TV picker on top: pick a TV and it plays there.
                Side(Icons.Filled.Tv, "On TV") { play(); c.st.sheet = Sheet.Cast(video = true) }
                Side(Icons.Filled.Info, "Details") {
                    if (mv != null) c.st.push(Screen.MoviePage(mv.id)) else if (sh != null) { c.st.season = null; c.st.push(Screen.ShowPage(sh.id)) }
                }
            }
        }
    }
}

@Composable
private fun Side(icon: ImageVector, label: String, on: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.width(60.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(if (on) C.Amber else Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (on) C.OnAmber else Color.White, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = T.ui(12.sp, 600), color = Color.White, maxLines = 1)
    }
}

fun toggleSaved(c: Ctx, id: String, title: String) {
    val saved = id in c.settings.watchlist
    c.repo.updateSettings { s -> s.copy(watchlist = if (saved) s.watchlist - id else listOf(id) + (s.watchlist - id)) }
    c.toast(if (saved) "Removed $title from Saved" else "Saved $title · it's on Home")
}

/** Save for later (movie and show pages). */
@Composable
fun SaveButton(c: Ctx, id: String, title: String) {
    val saved = id in c.settings.watchlist
    Box(Modifier.size(44.dp).clip(CircleShape).background(if (saved) C.Amber else C.Card).clickable { toggleSaved(c, id, title) }, contentAlignment = Alignment.Center) {
        Icon(if (saved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, if (saved) "Saved" else "Save for later", tint = if (saved) C.OnAmber else C.Fg, modifier = Modifier.size(20.dp))
    }
}
