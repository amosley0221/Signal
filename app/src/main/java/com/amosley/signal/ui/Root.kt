package com.amosley.signal.ui

import androidx.compose.foundation.layout.isImeVisible
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amosley.signal.SignalApp
import com.amosley.signal.core.Origin
import com.amosley.signal.core.Track
import com.amosley.signal.core.UserPlaylist
import com.amosley.signal.data.DlState
import com.amosley.signal.data.LibraryView
import com.amosley.signal.data.PcStatus
import com.amosley.signal.data.Settings
import com.amosley.signal.playback.PlayerUi
import com.amosley.signal.ui.screens.ActivityScreen
import com.amosley.signal.ui.screens.AlbumScreen
import com.amosley.signal.ui.screens.ArtistScreen
import com.amosley.signal.ui.screens.LibraryPane
import com.amosley.signal.ui.screens.MiniPlayer
import com.amosley.signal.ui.screens.MovieScreen
import com.amosley.signal.ui.screens.NowPlayingContent
import com.amosley.signal.ui.screens.PairScreen
import com.amosley.signal.ui.screens.PhoneFoldersScreen
import com.amosley.signal.ui.screens.SettingsScreen
import com.amosley.signal.ui.screens.PlaylistScreen
import com.amosley.signal.ui.screens.SearchScreen
import com.amosley.signal.ui.screens.SheetHost
import com.amosley.signal.ui.screens.ShowScreen
import com.amosley.signal.ui.screens.SyncScreen
import com.amosley.signal.ui.screens.VideoScreen
import com.amosley.signal.ui.theme.C
import com.amosley.signal.ui.theme.T
import kotlinx.coroutines.delay

/** Everything a screen needs, snapshotted once per recomposition. */
class Ctx(
    val app: SignalApp,
    val st: AppState,
    val lib: LibraryView,
    val player: PlayerUi,
    val settings: Settings,
    val status: PcStatus,
    val dl: Map<String, DlState>,
    val unfolded: Boolean,
    val playlists: List<UserPlaylist>,
    /** Bumps when custom art changes; read so art recomposes. */
    val artVersion: Int = 0,
    val favorites: Set<String> = emptySet(),
) {
    val repo get() = app.repo
    /** "phone" or "tablet". */
    val device: String get() = app.deviceWord
    val hub get() = app.hub
    val pcName: String get() = settings.pc?.name ?: "PC"

    /** Song art: custom album art first, then the file's own cover. */
    fun art(t: Track): Any? = repo.albumArtFile(t.albumKey) ?: repo.savedCover(t.albumKey) ?: fileArt(t)

    fun albumArt(a: com.amosley.signal.core.Album): Any? = repo.albumArtFile(a.key) ?: repo.savedCover(a.key) ?: a.artTrack?.let { fileArt(it) }

    /** Artist picture: one you set or generated, else the art of one of their songs. */
    fun artistArt(name: String): Any? = repo.artistArtFile(name) ?: lib.artistTracks(name).firstOrNull()?.let { art(it) }

    private fun fileArt(t: Track): Any? = when (t.origin) {
        Origin.PC -> if (t.hasArt) repo.artUrl(t.id, version = t.mtime) else null
        Origin.PHONE -> t.uri.takeIf { it.startsWith("content://") }?.let { "$it/albumart" }
    }

    fun dlState(id: String): DlState = dl[id] ?: DlState.None
    fun unavailable(t: Track): Boolean = t.origin == Origin.PC && dlState(t.id) !is DlState.Done && (settings.offline || !status.reachable)
    fun track(id: String): Track? = lib.tracks.firstOrNull { it.id == id }
    fun toast(msg: String) = app.toast(msg)
    fun isFavorite(id: String) = id in favorites
    fun toggleFavorite(t: Track) {
        val now = repo.toggleFavorite(t.id)
        toast(if (now) "Added to Favorites" else "Removed from Favorites")
    }

    fun srcLabel(t: Track): String = when {
        player.current?.id == t.id && player.output != null -> "Playing on ${player.output}"
        t.origin == Origin.PHONE -> "On device"
        else -> when (val d = dlState(t.id)) {
            is DlState.Done -> "Downloaded"
            is DlState.Running -> "Downloading ${(d.progress * 100).toInt()}%"
            is DlState.Queued -> "Queued"
            else -> "Stream from $pcName"
        }
    }
}

@Composable
fun SignalRoot(st: AppState) {
    val app = LocalContext.current.applicationContext as SignalApp
    val lib by app.repo.library.collectAsState()
    val player by app.hub.ui.collectAsState()
    val settings by app.repo.settings.collectAsState()
    val status by app.repo.status.collectAsState()
    val dl by app.repo.downloads.states.collectAsState()
    val playlists by app.repo.playlists.collectAsState()
    val artVersion by app.repo.artVersion.collectAsState()
    val favorites by app.repo.favorites.collectAsState()

    LaunchedEffect(Unit) {
        app.toasts.collect { msg ->
            st.toast = msg
        }
    }
    LaunchedEffect(st.toast) {
        if (st.toast != null) {
            delay(2600)
            st.toast = null
        }
    }
    LaunchedEffect(settings.pc == null, settings.skippedPairing) {
        if (settings.pc == null && !settings.skippedPairing && st.screen != Screen.Pair) st.push(Screen.Pair)
    }

    BackHandler(enabled = st.sheet != null || st.nowPlayingPane || st.stack.size > 1 || st.section != Section.HOME) { st.back() }

    BoxWithConstraints(Modifier.fillMaxSize().background(C.Bg)) {
        val unfolded = maxWidth >= 600.dp
        val c = Ctx(app, st, lib, player, settings, status, dl, unfolded, playlists, artVersion, favorites)
        val screen = st.screen
        when {
            screen is Screen.Video -> VideoScreen(c, screen)
            screen is Screen.Pair -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars)) { PairScreen(c) }
            unfolded -> Unfolded(c)
            else -> Folded(c)
        }
        // Over a video only the TV picker opens (from its Cast button, or "On TV" in Discover).
        if (screen !is Screen.Video || st.sheet is Sheet.Cast) SheetHost(c)
        AnimatedVisibility(
            visible = st.toast != null, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp),
        ) {
            Box(Modifier.clip(com.amosley.signal.ui.theme.Shapes.pill).background(C.Fg).padding(horizontal = 18.dp, vertical = 11.dp)) {
                Text(st.toast ?: "", style = T.ui(13.5.sp, 500), color = C.Bg)
            }
        }
    }
}

@Composable
private fun ScreenContent(c: Ctx, screen: Screen) {
    when (screen) {
        is Screen.Library -> LibraryPane(c)
        is Screen.Album -> AlbumScreen(c, screen.key)
        is Screen.Playlist -> PlaylistScreen(c, screen.id)
        is Screen.Artist -> ArtistScreen(c, screen.name)
        is Screen.ShowPage -> ShowScreen(c, screen.id)
        is Screen.MoviePage -> MovieScreen(c, screen.id)
        is Screen.Sync -> SyncScreen(c)
        is Screen.Activity -> ActivityScreen(c)
        is Screen.Search -> SearchScreen(c)
        is Screen.Pair -> PairScreen(c)
        is Screen.PhoneFolders -> PhoneFoldersScreen(c)
        is Screen.Settings -> SettingsScreen(c)
        is Screen.Video -> Unit
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Folded(c: Ctx) {
    // While typing, the keyboard needs the room: hide the mini player and tabs so the page above keeps its space.
    val typing = WindowInsets.isImeVisible
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
        Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)) {
            ScreenContent(c, c.st.screen)
        }
        if (!typing) {
            if (c.player.current != null) MiniPlayer(c)
            BottomNav(c)
        }
    }
}

@Composable
private fun Unfolded(c: Ctx) {
    val screen = c.st.screen
    Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars)) {
        IconRail(c)
        if (screen is Screen.Search) {
            Box(Modifier.weight(1f).fillMaxHeight()) { SearchScreen(c) }
            return@Row
        }
        // Nothing opened: the library uses the whole width (more columns), with a mini player while music plays.
        // Opening an album, show, movie or Now Playing splits it: library on the left, that on the right.
        // The library stays in the same place in both cases, so its scroll position is kept.
        val split = screen !is Screen.Library || c.st.nowPlayingPane
        Column(
            (if (split) Modifier.width(340.dp) else Modifier.weight(1f)).fillMaxHeight().drawBehind {
                if (split) drawRect(C.Hair, Offset(size.width - 1.dp.toPx(), 0f), Size(1.dp.toPx(), size.height))
            },
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) { LibraryPane(c) }
            // Mini player: under the library, unless Now Playing itself is open on the right.
            val showMini = if (split) !c.st.nowPlayingPane && screen !is Screen.Library else true
            if (showMini && c.player.current != null) MiniPlayer(c)
        }
        if (split) Box(Modifier.weight(1f).fillMaxHeight()) {
            if (c.st.nowPlayingPane || screen is Screen.Library) NowPlayingContent(c, pane = true) else ScreenContent(c, screen)
        }
    }
}

@Composable
private fun BottomNav(c: Ctx) {
    // A floating pill dock: icons, with the open section as a filled pill that also shows its name.
    Box(Modifier.fillMaxWidth().background(C.Bg).padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().height(60.dp).clip(com.amosley.signal.ui.theme.Shapes.pill).background(C.Card)
                .border(1.dp, C.Hair, com.amosley.signal.ui.theme.Shapes.pill).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DOCK.forEach { s ->
                val active = c.st.section == s
                Row(
                    Modifier
                        .weight(if (active) 1.9f else 1f)
                        .fillMaxHeight()
                        .clip(com.amosley.signal.ui.theme.Shapes.pill)
                        .background(if (active) C.Fg else Color.Transparent)
                        .clickable { c.st.goSection(s) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(sectionIcon(s), s.label, tint = if (active) C.Bg else C.Muted, modifier = Modifier.size(22.dp))
                    if (active) {
                        Spacer(Modifier.width(6.dp))
                        Text(if (s == Section.TV) "TV" else s.label, style = T.ui(13.sp, 700), color = C.Bg, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Settings has no place in the bar: it's the gear at the top of Home and each library page. */
private val DOCK = listOf(Section.HOME, Section.DISCOVER, Section.MUSIC, Section.MOVIES, Section.TV)

/** Unfolded: a slim icon bar down the left side with the sections, Search and Settings. */
@Composable
private fun IconRail(c: Ctx) {
    val screen = c.st.screen
    Column(Modifier.width(76.dp).fillMaxHeight().padding(start = 10.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.fillMaxHeight().fillMaxWidth().clip(com.amosley.signal.ui.theme.Shapes.tile).background(C.Card).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val onPage = screen is Screen.Search || screen is Screen.Settings
            DOCK.forEach { s -> RailItem(sectionIcon(s), if (s == Section.TV) "TV" else s.label, c.st.section == s && !onPage) { c.st.nowPlayingPane = false; c.st.goSection(s) } }
            Spacer(Modifier.weight(1f))
            RailItem(Icons.Filled.Search, "Search", screen is Screen.Search) { c.st.push(Screen.Search) }
            RailItem(Icons.Filled.Settings, "Settings", screen is Screen.Settings) { c.st.push(Screen.Settings) }
        }
    }
}

@Composable
private fun RailItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(width = 48.dp, height = 34.dp).clip(com.amosley.signal.ui.theme.Shapes.pill).background(if (active) C.Fg else Color.Transparent), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (active) C.Bg else C.Muted, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text(label, style = T.ui(10.5.sp, 600), color = if (active) C.Fg else C.Muted, maxLines = 1)
    }
}

private fun sectionIcon(s: Section) = when (s) {
    Section.HOME -> Icons.Filled.Home
    Section.DISCOVER -> Icons.Filled.Explore
    Section.MUSIC -> Icons.Filled.MusicNote
    Section.MOVIES -> Icons.Filled.Movie
    Section.TV -> Icons.Filled.Tv
    Section.SETTINGS -> Icons.Filled.Settings
}

@Composable
fun Gap(h: Int) = Spacer(Modifier.height(h.dp))
