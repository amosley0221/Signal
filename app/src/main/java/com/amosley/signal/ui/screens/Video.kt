package com.amosley.signal.ui.screens

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.util.Rational
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C as MC
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import com.amosley.signal.data.PlayInfo
import kotlinx.coroutines.launch
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.amosley.signal.core.Chapter
import com.amosley.signal.core.Episode
import com.amosley.signal.core.Fmt
import com.amosley.signal.core.Movie
import com.amosley.signal.core.Origin
import com.amosley.signal.ui.components.OutlineBtn
import com.amosley.signal.ui.components.Spinner
import com.amosley.signal.core.Show
import com.amosley.signal.core.Subtitle
import com.amosley.signal.core.resolutionLabel
import com.amosley.signal.data.DlState
import com.amosley.signal.playback.RemoteItem
import com.amosley.signal.playback.RemoteState
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.collectAsState
import com.amosley.signal.ui.Ctx
import com.amosley.signal.ui.Screen
import com.amosley.signal.ui.Sheet
import com.amosley.signal.ui.VideoKind
import com.amosley.signal.ui.components.Art
import com.amosley.signal.ui.components.Chip
import com.amosley.signal.ui.components.FilledBtn
import com.amosley.signal.ui.components.Mono
import com.amosley.signal.ui.components.SquareBtn
import com.amosley.signal.ui.theme.C
import com.amosley.signal.ui.theme.T
import kotlinx.coroutines.delay

fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

// ---- Movie detail -------------------------------------------------------------------------------

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MetaRow(c: Ctx, certificate: String?, rating: Double?, matchedBy: String?, phoneFix: (() -> Unit)? = null, pcFix: (() -> Unit)? = null) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        certificate?.let { Chip(it, bg = Color.Transparent, fg = C.Fg, border = C.HairStrong) }
        rating?.let { Chip("★ ${"%.1f".format(it)}", bg = C.AmberTint, fg = C.AmberText) }
        val source = when (matchedBy) {
            "ON THIS PHONE" -> null
            "ITUNES" -> "Details from Apple TV"
            "TVMAZE" -> "Details from TVmaze"
            null -> null
            else -> "Matched by $matchedBy"
        }
        source?.let { Mono(it, style = T.metaMono, color = C.Faint) }
        when {
            phoneFix != null -> Mono(if (matchedBy == "ON THIS PHONE") "Find details" else "Wrong title? Fix match", style = T.metaMono, color = C.AmberText,
                modifier = Modifier.clickable(onClick = phoneFix))
            pcFix != null -> Mono("Wrong title? Fix match", style = T.metaMono, color = C.AmberText, modifier = Modifier.clickable(onClick = pcFix))
        }
    }
}

@Composable
private fun Backdrop(c: Ctx, key: String, url: String?, height: Int) {
    Box(Modifier.fillMaxWidth().height(height.dp)) {
        Art(key, url?.let { c.repo.remoteUrl(it) }, Modifier.fillMaxSize(), shape = androidx.compose.ui.graphics.RectangleShape)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.2f), Color.Transparent, C.Bg))))
        BackButton(c, Modifier.padding(16.dp), onArt = true)
    }
}

@Composable
fun MovieScreen(c: Ctx, id: String) {
    val m = c.lib.movie(id) ?: return Missing(c)
    // Several copies of this movie: pick which file Play uses (defaults to the one on the poster).
    val all = listOf(m) + m.versions
    var pick by remember(id) { mutableStateOf(m.id) }
    val chosen = all.firstOrNull { it.id == pick } ?: m
    LazyColumn(Modifier.fillMaxSize()) {
        item { Backdrop(c, m.title + "bd", m.backdropUrl, 300) }
        item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Art(m.title, m.posterUrl?.let { c.repo.remoteUrl(it) }, Modifier.width(110.dp).aspectRatio(2f / 3f))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.title, style = T.videoTitle, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(listOfNotNull(m.year?.toString(), if (m.durationMs > 0) Fmt.runtime(m.durationMs) else null, m.genres.firstOrNull()).joinToString(" · "), style = T.meta, color = C.Muted)
                        Text(
                            listOfNotNull(m.director?.let { "Directed by $it" }, if (m.origin == Origin.PHONE) "On this ${c.device}" else if (c.dlState(m.id) is DlState.Done) "Downloaded" else "Stream from ${c.pcName}").joinToString(" · "),
                            style = T.ui(12.5.sp), color = C.Faint,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val label = when {
                        m.watched -> "Watch again"
                        m.viewOffsetMs > 60_000 -> "Resume · ${Fmt.dur(m.durationMs - m.viewOffsetMs)} left"
                        else -> "Play"
                    }
                    FilledBtn(label, icon = Icons.Filled.PlayArrow, modifier = Modifier.weight(1f)) { c.st.push(Screen.Video(chosen.id, VideoKind.MOVIE)) }
                    Spacer(Modifier.width(10.dp))
                    SaveButton(c, m.id, m.title)
                    if (m.origin == Origin.PC) {
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(C.Card), contentAlignment = Alignment.Center) {
                            DlButton(c, m.id, m.origin, 40) { c.repo.download(m); c.toast("Downloading ${m.title}") }
                        }
                    }
                }
                if (all.size > 1) {
                    Spacer(Modifier.height(12.dp))
                    Mono("${all.size} versions", color = C.Muted)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        all.forEach { v ->
                            val on = v.id == chosen.id
                            val label = listOfNotNull(
                                v.resolution, v.container?.uppercase(), if (v.size > 0) Fmt.bytes(v.size) else null,
                                if (v.origin == Origin.PHONE) "On phone" else null,
                            ).joinToString(" · ").ifEmpty { "Version" }
                            Box(
                                Modifier.clip(com.amosley.signal.ui.theme.Shapes.pill).background(if (on) C.Amber else Color.Transparent).border(1.dp, if (on) C.Amber else C.HairStrong, com.amosley.signal.ui.theme.Shapes.pill)
                                    .clickable { pick = v.id }.padding(horizontal = 10.dp, vertical = 7.dp),
                            ) { Text(label, style = T.ui(12.5.sp, 600), color = if (on) C.OnAmber else C.Fg) }
                        }
                    }
                }
                if (m.viewOffsetMs > 0 && m.durationMs > 0 && !m.watched) {
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(com.amosley.signal.ui.theme.Shapes.pill).background(C.HairStrong)) {
                        Box(Modifier.fillMaxWidth(m.viewOffsetMs.toFloat() / m.durationMs).height(4.dp).clip(com.amosley.signal.ui.theme.Shapes.pill).background(C.AmberLine))
                    }
                }
                Spacer(Modifier.height(16.dp))
                MetaRow(c, m.certificate, m.rating, m.matchedBy,
                    phoneFix = if (m.id.startsWith("locv:")) ({ c.st.sheet = Sheet.FixMatch(movieId = m.id, showKey = null) }) else null,
                    pcFix = { c.st.sheet = Sheet.PcFixMatch(m.id, "movie", m.title, m.year) })
                m.synopsis?.let {
                    Spacer(Modifier.height(14.dp))
                    Text(it, style = T.ui(14.5.sp, lineHeight = 22.sp), color = C.Fg.copy(alpha = 0.85f))
                }
                if (m.cast.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Mono("Cast", color = C.Muted)
                    Text(m.cast.joinToString(", "), style = T.ui(13.5.sp), color = C.Muted, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

// ---- Show page ----------------------------------------------------------------------------------

@Composable
fun ShowScreen(c: Ctx, id: String) {
    val show = c.lib.shows.firstOrNull { it.id == id } ?: return Missing(c)
    val eps = show.allEpisodes
    // Same rules as the Continue watching / Up next rows.
    // The show page always offers where you left off, however long ago (no Continue Watching cut-off here).
    val next = com.amosley.signal.core.Watching.continueWatching(emptyList(), listOf(show), maxAge = Long.MAX_VALUE).firstOrNull()?.episode
        ?: com.amosley.signal.core.Watching.upNext(listOf(show), maxAge = Long.MAX_VALUE).firstOrNull()?.episode
        ?: eps.firstOrNull { !it.watched } ?: eps.firstOrNull()
    val seasonNo = c.st.season ?: next?.season ?: show.seasons.firstOrNull()?.number ?: 1
    val season = show.seasons.firstOrNull { it.number == seasonNo }
    LazyColumn(Modifier.fillMaxSize()) {
        item { Backdrop(c, show.title + "bd", show.backdropUrl, 280) }
        item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(show.title, style = T.videoTitle)
                Spacer(Modifier.height(4.dp))
                Text(
                    listOfNotNull("${show.seasons.size} season${if (show.seasons.size != 1) "s" else ""}", "${show.episodeCount} episodes", show.genres.firstOrNull(), c.pcName).joinToString(" · "),
                    style = T.meta, color = C.Muted,
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (next != null) {
                        FilledBtn("${if (next.viewOffsetMs > 0) "Continue" else "Play"} · E${next.episode} ${next.title}", icon = Icons.Filled.PlayArrow, modifier = Modifier.weight(1f)) {
                            c.st.push(Screen.Video(next.id, VideoKind.EPISODE, show.id))
                        }
                        Spacer(Modifier.width(10.dp))
                    }
                    SaveButton(c, show.id, show.title)
                }
                Spacer(Modifier.height(16.dp))
                MetaRow(c, show.certificate, show.rating, show.matchedBy,
                    phoneFix = if (show.id.startsWith("locs:")) ({ c.st.sheet = Sheet.FixMatch(movieId = null, showKey = show.id) }) else null,
                    pcFix = { c.st.sheet = Sheet.PcFixMatch(show.id, "tv", show.title, show.year) })
                show.synopsis?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, style = T.ui(14.5.sp, lineHeight = 22.sp), color = C.Fg.copy(alpha = 0.85f))
                }
                if (show.cast.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Mono("Cast", color = C.Muted)
                    Text(show.cast.joinToString(", "), style = T.ui(13.5.sp), color = C.Muted, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    show.seasons.forEach { s ->
                        val on = s.number == seasonNo
                        Box(
                            Modifier.height(32.dp).clip(com.amosley.signal.ui.theme.Shapes.pill).background(if (on) C.Fg else Color.Transparent).border(1.dp, if (on) C.Fg else C.HairStrong, com.amosley.signal.ui.theme.Shapes.pill)
                                .clickable { c.st.season = s.number }.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(if (on) "Season ${s.number}" else "Season ${s.number} · ${s.episodes.size} ep", style = T.ui(13.sp, 600), color = if (on) C.Bg else C.Fg) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (!show.id.startsWith("locs:")) {
                    // Download a whole season or the whole series at once (episodes on the PC only).
                    val seasonEps = season?.episodes.orEmpty().filter { it.uri.isEmpty() }
                    val allEps = show.seasons.flatMap { it.episodes }.filter { it.uri.isEmpty() }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (seasonEps.isNotEmpty()) DownloadGroupBtn(c, "Season $seasonNo", seasonEps) { seasonEps.forEach { c.repo.download(it, show) } }
                        if (show.seasons.size > 1 && allEps.isNotEmpty()) DownloadGroupBtn(c, "All ${show.seasons.size} seasons", allEps) { allEps.forEach { c.repo.download(it, show) } }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        items(season?.episodes.orEmpty(), key = { "ep-${it.id}" }) { ep -> EpisodeRow(c, show, ep) }
        item { Spacer(Modifier.height(30.dp)) }
    }
}

@Composable
private fun EpisodeRow(c: Ctx, show: Show, ep: Episode) {
    Row(Modifier.fillMaxWidth().clickable { c.st.push(Screen.Video(ep.id, VideoKind.EPISODE, show.id)) }.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Art(ep.title, ep.thumbUrl?.let { c.repo.remoteUrl(it) }, Modifier.size(128.dp, 72.dp)) {
            if (ep.viewOffsetMs > 0 && ep.durationMs > 0 && !ep.watched) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(ep.viewOffsetMs.toFloat() / ep.durationMs).height(3.dp).background(C.Amber))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mono("E${ep.episode} · ${Fmt.runtime(ep.durationMs)}", style = T.metaMono, color = C.Faint, modifier = Modifier.weight(1f))
                if (ep.watched) Icon(Icons.Filled.Check, "Watched", tint = C.Green, modifier = Modifier.size(14.dp))
                DlButton(c, ep.id, if (ep.uri.isNotEmpty()) Origin.PHONE else Origin.PC, 28) { c.repo.download(ep, show) }
            }
            Text(ep.title, style = T.ui(14.5.sp, 600), maxLines = 1, overflow = TextOverflow.Ellipsis)
            ep.summary?.let { Text(it, style = T.ui(12.5.sp), color = C.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

// ---- Video player -------------------------------------------------------------------------------

private data class VideoSource(
    val id: String,
    val title: String,
    val subtitle: String,
    val uri: Uri?,
    val remoteUrl: String?,
    val startMs: Long,
    val durationMs: Long,
    val subtitles: List<Subtitle>,
    val chapters: List<Chapter>,
    val width: Int,
    val height: Int,
    val origin: Origin,
    val next: Screen.Video?,
)

private fun resolve(c: Ctx, s: Screen.Video): VideoSource? {
    fun uri(id: String, origin: Origin, phoneUri: String) = c.repo.playUri(id, origin, phoneUri)
    return when (s.kind) {
        VideoKind.MOVIE -> c.lib.movie(s.id)?.let { m: Movie ->
            VideoSource(m.id, m.title, listOfNotNull(m.year?.toString(), m.certificate).joinToString(" · "), uri(m.id, m.origin, m.uri),
                if (m.origin == Origin.PC) c.repo.speakerStreamUrl(m.id) else null, if (m.watched) 0 else m.viewOffsetMs, m.durationMs, m.subtitles, m.chapters, m.width, m.height, m.origin, null)
        }
        VideoKind.EPISODE -> {
            val show = c.lib.shows.firstOrNull { it.id == s.showId } ?: c.lib.shows.firstOrNull { sh -> sh.allEpisodes.any { it.id == s.id } }
            val eps = show?.allEpisodes.orEmpty()
            val i = eps.indexOfFirst { it.id == s.id }
            val ep = eps.getOrNull(i) ?: return null
            val nxt = eps.getOrNull(i + 1)?.let { Screen.Video(it.id, VideoKind.EPISODE, show!!.id) }
            val epOrigin = if (ep.uri.isNotEmpty()) Origin.PHONE else Origin.PC
            VideoSource(ep.id, "${show!!.title} · S${ep.season}E${ep.episode} ${ep.title}", Fmt.runtime(ep.durationMs), uri(ep.id, epOrigin, ep.uri),
                if (epOrigin == Origin.PC) c.repo.speakerStreamUrl(ep.id) else null, if (ep.watched) 0 else ep.viewOffsetMs, ep.durationMs, ep.subtitles, ep.chapters, ep.width, ep.height, epOrigin, nxt)
        }
        VideoKind.MUSIC_VIDEO -> c.lib.videos.firstOrNull { it.id == s.id }?.let { v ->
            VideoSource(v.id, v.title, listOfNotNull(v.artist, v.album).joinToString(" · "), uri(v.id, v.origin, v.uri),
                if (v.origin == Origin.PC) c.repo.speakerStreamUrl(v.id) else null, 0, v.durationMs,
                emptyList(), emptyList(), v.width, v.height, v.origin, null)
        }
    }
}

private val SPEEDS = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)

@Composable
fun VideoScreen(c: Ctx, screen: Screen.Video) {
    val src = remember(screen) { resolve(c, screen) }
    if (src == null || src.uri == null) {
        Column(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.statusBars).padding(20.dp)) {
            BackButton(c, onArt = true)
            Spacer(Modifier.height(20.dp))
            Mono(if (c.settings.offline) "Not downloaded — you're offline" else "Can't reach ${c.pcName}", color = C.accent.textDark)
        }
        return
    }
    val context = LocalContext.current
    val activity = context.findActivity()
    val app = c.app
    val player = remember(screen) {
        // The bundled decoders play DTS, TrueHD and Dolby sound that phones can't decode themselves.
        ExoPlayer.Builder(context, androidx.media3.exoplayer.DefaultRenderersFactory(context).setExtensionRendererMode(androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, OkHttpDataSource.Factory(app.repo.http))))
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
            .build()
    }
    var full by remember { mutableStateOf(false) }
    var ui by remember { mutableStateOf(true) }
    var subs by remember { mutableStateOf(true) }
    var speedIdx by remember { mutableStateOf(0) }
    var pos by remember { mutableLongStateOf(src.startMs) }
    var dur by remember { mutableLongStateOf(src.durationMs) }
    var playing by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    var buffering by remember { mutableStateOf(true) }
    // Keep the screen awake while the video plays or loads (paused, the phone may sleep as usual).
    val hostView = androidx.compose.ui.platform.LocalView.current
    val awake = playing || buffering
    DisposableEffect(awake) {
        hostView.keepScreenOn = awake
        onDispose { hostView.keepScreenOn = false }
    }
    var error by remember { mutableStateOf<String?>(null) }
    val casting = app.videoCast
    val fromPc = src.uri.scheme?.startsWith("http") == true

    val scope = rememberCoroutineScope()
    // How it plays: null = the file as it is, else a size the PC converts it to while it plays.
    var quality by remember(screen) { mutableStateOf<String?>(null) }
    var audioIdx by remember(screen) { mutableStateOf<Int?>(null) }
    var info by remember(screen) { mutableStateOf<PlayInfo?>(null) }
    var note by remember(screen) { mutableStateOf<String?>(null) }
    var options by remember(screen) { mutableStateOf(false) }
    var tracks by remember(screen) { mutableStateOf(Tracks.EMPTY) }

    fun load(q: String?, audio: Int?, atMs: Long) {
        val url = q?.let { c.repo.convertedUrl(src.id, it, audio ?: 0, atMs) }
        quality = if (url != null) q else null
        audioIdx = audio
        error = null
        buffering = true
        // Subtitles inside the file come along by themselves when it plays as it is; converted video needs them fetched.
        val inside = if (url != null) info?.subtitles.orEmpty() else emptyList()
        val item = MediaItem.Builder().setUri(url?.let(Uri::parse) ?: src.uri).setMediaId(src.id)
            .apply { if (url != null) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setSubtitleConfigurations((src.subtitles + inside).mapNotNull { s ->
                val subUrl = c.repo.remoteUrl(s.url) ?: return@mapNotNull null
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUrl))
                    .setMimeType(if (s.format == "vtt" || s.url.endsWith(".vtt")) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage(s.language).setLabel(s.label)
                    .setSelectionFlags(if (s == src.subtitles.firstOrNull()) MC.SELECTION_FLAG_DEFAULT else 0)
                    .build()
            })
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides().build()
        player.setMediaItem(item, atMs)
        player.prepare()
        player.play()
    }
    /** The phone can't play the file as it is: let the PC convert it. False when that isn't possible either. */
    fun convertInstead(orElse: () -> Unit) {
        if (!fromPc || quality != null) { orElse(); return }
        val at = player.currentPosition.takeIf { it > 0 } ?: src.startMs
        buffering = true
        scope.launch {
            val i = info ?: c.repo.playInfo(src.id)
            info = i
            val best = i?.takeIf { it.canConvert }?.qualities?.firstOrNull()
            if (best == null) { buffering = false; orElse(); return@launch }
            note = "This ${c.device} can't play the original, so ${c.pcName} converts it"
            load(best.id, audioIdx, at)
        }
    }

    // On mobile data, ask the PC first: a big file is converted down unless Settings says otherwise.
    val metered = remember(screen) { fromPc && c.settings.mobileVideo != "original" && (context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered }
    LaunchedEffect(screen) {
        if (fromPc) info = c.repo.playInfo(src.id)
        if (metered) {
            val i = info?.takeIf { it.canConvert }
            val q = i?.atMost(c.settings.mobileVideo)
            if (q != null && (i.kbps == 0 || i.kbps > q.kbps * 1.3)) {
                note = "Smaller on mobile data · change it in Settings"
                load(q.id, null, src.startMs)
            } else load(null, null, src.startMs)
        }
    }

    // What a TV gets: the file itself when it can play it, otherwise the version converted by the PC.
    LaunchedEffect(screen, info, quality, audioIdx) {
        val i = info
        val tvQuality = if (i?.canConvert == true && (!i.webSafe || quality != null)) quality ?: i.qualities.firstOrNull()?.id else null
        val tvUrl = tvQuality?.takeIf { src.remoteUrl != null }?.let { c.repo.convertedTvUrl(src.id, it, audioIdx ?: 0) }
        val url = tvUrl ?: src.remoteUrl ?: app.hub.localServer.urlFor(src.id, src.uri, "video/mp4")
        app.currentVideoItem = url?.let { RemoteItem(it, src.title, null, null, null, if (tvUrl != null) com.amosley.signal.cast.HLS_MIME else "video/mp4", src.durationMs, isVideo = true) }
    }

    DisposableEffect(screen) {
        app.hub.pause()
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                // Background downloads wait while a video streams from the PC, so it gets the disk and Wi-Fi.
                app.videoStreaming = fromPc && (isPlaying || player.playbackState == Player.STATE_BUFFERING)
            }
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                buffering = false
                app.videoStreaming = false
                // 3xxx = the file couldn't be read, 4xxx = it couldn't be decoded, 5xxx = its sound couldn't be played.
                if (e.errorCode in 3000..5999 && fromPc && quality == null) { convertInstead { error = "This ${c.device} can't play this video's format, and ${c.pcName} can't convert it." }; return }
                error = when (e.errorCode) {
                    androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                    -> "This ${c.device} can't play this video's format. Try Cast to play it on a TV."
                    androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                    androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                    -> "Couldn't load this from ${c.pcName}. Check that it's on and reachable, then try again."
                    else -> "Can't play this · ${e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')}"
                }
            }
            override fun onTracksChanged(t: Tracks) {
                tracks = t
                // No error is raised for a picture or sound the phone can't decode: it just plays black or silent.
                fun unplayable(type: Int) = t.groups.filter { it.type == type }.let { g -> g.isNotEmpty() && g.none { it.isSupported } }
                if (quality == null && fromPc && (unplayable(MC.TRACK_TYPE_VIDEO) || unplayable(MC.TRACK_TYPE_AUDIO))) convertInstead {}
            }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) error = null
                app.videoStreaming = fromPc && (state == Player.STATE_BUFFERING || player.isPlaying)
                if (state == Player.STATE_ENDED) {
                    app.repo.reportProgress(src.id, dur, dur)
                    src.next?.let { c.st.stack[c.st.stack.lastIndex] = it }
                }
            }
        }
        player.addListener(listener)
        app.videoPosition = { player.currentPosition }
        if (!metered) load(null, null, src.startMs)
        onDispose {
            app.videoStreaming = false
            app.repo.reportProgress(src.id, player.currentPosition, player.duration.coerceAtLeast(dur))
            player.removeListener(listener)
            player.release()
            app.currentVideoItem = null
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { w -> WindowCompat.getInsetsController(w, w.decorView).show(WindowInsetsCompat.Type.systemBars()) }
        }
    }
    LaunchedEffect(casting) { if (casting != null) player.pause() }
    LaunchedEffect(subs) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, !subs).build()
    }
    LaunchedEffect(speedIdx) { player.playbackParameters = PlaybackParameters(SPEEDS[speedIdx]) }
    LaunchedEffect(screen) {
        var tick = 0
        while (true) {
            delay(500)
            if (app.videoCast == null) {
                pos = player.currentPosition
                if (player.duration > 0) dur = player.duration
            }
            if (++tick % 30 == 0 && player.isPlaying) app.repo.reportProgress(src.id, pos, dur)
        }
    }
    LaunchedEffect(ui, playing) {
        if (ui && playing) {
            delay(3500)
            ui = false
        }
    }
    LaunchedEffect(hint) { if (hint != null) { delay(900); hint = null } }
    LaunchedEffect(full) {
        val a = activity ?: return@LaunchedEffect
        val ctl = WindowCompat.getInsetsController(a.window, a.window.decorView)
        if (full) {
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
            if (!c.unfolded) a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ctl.show(WindowInsetsCompat.Type.systemBars())
            a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    val idleCast = remember { MutableStateFlow(RemoteState()) }
    val castState by (casting?.state ?: idleCast).collectAsState()
    val shownPos = if (casting != null) castState.positionMs else pos
    val shownPlaying = if (casting != null) castState.playing else playing
    fun seekBy(d: Long) {
        val to = (shownPos + d).coerceIn(0, dur.coerceAtLeast(0))
        if (casting != null) casting.seek(to) else player.seekTo(to)
    }
    fun toggle() {
        if (casting != null) { if (castState.playing) casting.pause() else casting.play() } else if (player.isPlaying) player.pause() else player.play()
    }
    val chapter = src.chapters.lastOrNull { it.startMs <= shownPos }

    Column(Modifier.fillMaxSize().background(Color.Black).then(if (full || c.st.pip) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars))) {
        BoxWithConstraints(
            (if (full || c.st.pip) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f)).background(Color.Black)
                .pointerInput(screen) {
                    detectTapGestures(
                        onTap = { ui = !ui },
                        onDoubleTap = { o -> if (o.x < size.width / 2) { seekBy(-10_000); hint = "-10 s" } else { seekBy(10_000); hint = "+10 s" } },
                    )
                }
                .pointerInput(screen) {
                    var startX = 0f
                    var mode = 0 // 1 = seek, 2 = brightness, 3 = volume
                    var acc = Offset.Zero
                    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    detectDragGestures(
                        onDragStart = { o -> startX = o.x; mode = 0; acc = Offset.Zero },
                        onDragEnd = { if (mode == 1) seekBy((acc.x / size.width * 90_000).toLong()); mode = 0 },
                    ) { change, amount ->
                        change.consume()
                        acc += amount
                        if (mode == 0 && acc.getDistance() > 24f) mode = if (kotlin.math.abs(acc.x) > kotlin.math.abs(acc.y)) 1 else if (startX < size.width / 2) 2 else 3
                        when (mode) {
                            1 -> hint = "${if (acc.x >= 0) "+" else "-"}${Fmt.dur(kotlin.math.abs((acc.x / size.width * 90_000).toLong()))}"
                            2 -> activity?.window?.let { w ->
                                val lp = w.attributes
                                val cur = if (lp.screenBrightness < 0) 0.5f else lp.screenBrightness
                                lp.screenBrightness = (cur - amount.y / size.height).coerceIn(0.02f, 1f)
                                w.attributes = lp
                                hint = "Brightness ${(lp.screenBrightness * 100).toInt()}%"
                            }
                            3 -> {
                                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                if (kotlin.math.abs(acc.y) > size.height / max / 1.5f) {
                                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (acc.y < 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
                                    acc = Offset(acc.x, 0f)
                                }
                                hint = "Volume ${audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max}%"
                            }
                        }
                    }
                },
        ) {
            if (casting == null) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShutterBackgroundColor(android.graphics.Color.BLACK)
                            this.player = player
                        }
                    },
                    update = { it.player = player },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Cast, null, tint = C.Amber, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.height(8.dp))
                    Mono("Playing on ${casting.name}", color = Color.White)
                }
            }
            hint?.let {
                Box(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(it, style = T.mono(13.sp, 600), color = Color.White)
                }
            }
            // Loading / error state, shown even when the controls are hidden.
            if (casting == null && (error != null || (buffering && !ui))) {
                Column(
                    Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (error != null) {
                        Text(error!!, style = T.ui(14.sp, 600), color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Spacer(Modifier.height(10.dp))
                        OutlineBtn("Try again", color = Color.White, border = Color.White.copy(alpha = 0.4f)) { error = null; buffering = true; player.prepare(); player.play() }
                    } else {
                        Spinner(Modifier.size(28.dp), color = Color.White)
                        Spacer(Modifier.height(8.dp))
                        Mono(if (fromPc) "Loading from ${c.pcName}…" else "Loading…", color = Color.White)
                    }
                }
            }
            if (ui && !c.st.pip) VideoOverlay(
                c, src, shownPos, dur, shownPlaying, full, subs, SPEEDS[speedIdx], chapter, loading = buffering && casting == null && error == null,
                onBack = { if (full) full = false else c.st.back() },
                onCast = { c.st.sheet = Sheet.Cast(video = true) },
                onSubs = { subs = !subs },
                onSpeed = { speedIdx = (speedIdx + 1) % SPEEDS.size },
                onToggle = { toggle() },
                onSeekBy = { seekBy(it) },
                onSeek = { to -> if (casting != null) casting.seek(to) else player.seekTo(to) },
                how = quality?.let { q -> info?.qualities?.firstOrNull { it.id == q }?.label ?: q } ?: "Original",
                hasSubs = tracks.groups.any { it.type == MC.TRACK_TYPE_TEXT },
                onOptions = { options = true },
                onPip = {
                    activity?.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
                },
                onFull = { full = !full },
                onNext = src.next?.let { n -> { c.st.stack[c.st.stack.lastIndex] = n } },
            )
            if (options && !c.st.pip) PlayOptions(
                info?.takeIf { it.canConvert && fromPc }, quality, tracks, audioIdx, onClose = { options = false },
                onQuality = { q -> if (q != quality) { note = null; load(q, audioIdx, player.currentPosition) } },
                onAudio = { i, group ->
                    if (quality != null) load(quality, i, player.currentPosition)
                    else if (group != null) {
                        audioIdx = i
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0)).build()
                    }
                },
                subsOn = subs,
                onSubtitle = { group ->
                    subs = group != null
                    if (group != null) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0)).build()
                },
            )
        }
        if (!full && !c.st.pip) {
            LazyColumn(Modifier.fillMaxSize().background(C.Bg)) {
                item {
                    Column(Modifier.padding(20.dp)) {
                        Text(src.title, style = T.ui(17.sp, 600))
                        Spacer(Modifier.height(4.dp))
                        Mono(
                            listOfNotNull(resolutionLabel(src.width, src.height), if (src.subtitles.isNotEmpty()) "Subtitles" else null, quality?.let { q -> "Converted to ${info?.qualities?.firstOrNull { it.id == q }?.label ?: q}" } ?: "Original quality",
                                if (src.origin == Origin.PHONE) "On this ${c.device}" else if (c.dlState(src.id) is DlState.Done) "Downloaded" else c.pcName).joinToString(" · "),
                            style = T.metaMono, color = C.Faint,
                        )
                        note?.takeIf { quality != null }?.let { Spacer(Modifier.height(6.dp)); Text(it, style = T.ui(13.sp), color = C.Muted) }
                        Spacer(Modifier.height(6.dp))
                        Mono("Double-tap sides ±10 s · swipe left edge for brightness, right for volume", style = T.metaMono, color = C.Faint, maxLines = 2)
                    }
                }
                if (src.chapters.isNotEmpty()) {
                    item { Mono("Chapters", color = C.Muted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
                    items(src.chapters, key = { "ch-${it.startMs}" }) { ch ->
                        val on = ch == chapter
                        Row(
                            Modifier.fillMaxWidth().background(if (on) C.Card else Color.Transparent)
                                .clickable { if (casting != null) casting.seek(ch.startMs) else player.seekTo(ch.startMs) }.padding(horizontal = 20.dp, vertical = 11.dp),
                        ) {
                            Text(Fmt.dur(ch.startMs), style = T.mono(12.sp, 500, 0.sp), color = if (on) C.AmberText else C.Faint, modifier = Modifier.width(70.dp))
                            Text(ch.title, style = T.ui(14.sp, 500))
                        }
                    }
                }
            }
        }
    }
}

/** Quality, sound and subtitle choices, over the video. */
@Composable
private fun PlayOptions(
    info: PlayInfo?, quality: String?, tracks: Tracks, audioIdx: Int?, onClose: () -> Unit, onQuality: (String?) -> Unit, onAudio: (Int, Tracks.Group?) -> Unit,
    subsOn: Boolean, onSubtitle: (Tracks.Group?) -> Unit,
) {
    @Composable fun Head(t: String) = Text(t, style = T.ui(12.5.sp, 600), color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp))
    @Composable fun Choice(label: String, detail: String?, on: Boolean, click: () -> Unit) = Row(
        Modifier.fillMaxWidth().clickable { click(); onClose() }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = T.ui(15.sp, if (on) 700 else 500), color = if (on) C.accent.textDark else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        detail?.let { Text(it, style = T.ui(12.5.sp), color = Color.White.copy(alpha = 0.6f)) }
    }
    fun name(g: Tracks.Group, fallback: String): String {
        val f = g.getTrackFormat(0)
        return f.label ?: f.language?.takeIf { it != "und" }?.let { java.util.Locale.forLanguageTag(it).displayLanguage } ?: fallback
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onClose)) {
        LazyColumn(Modifier.align(Alignment.CenterEnd).padding(10.dp).width(280.dp).clip(com.amosley.signal.ui.theme.Shapes.card).background(Color(0xF21A1A1F))) {
            if (info != null) item {
                Head("Quality")
                Choice("Original", if (info.kbps > 0) "%.1f Mbps".format(info.kbps / 1000f) else null, quality == null) { onQuality(null) }
                info.qualities.forEach { q -> Choice(q.label, "%.1f Mbps".format(q.kbps / 1000f), quality == q.id) { onQuality(q.id) } }
            }
            val sound = tracks.groups.filter { it.type == MC.TRACK_TYPE_AUDIO }
            // Converted video carries one sound track; the PC's list has the others.
            if (quality != null && (info?.audio?.size ?: 0) > 1) item {
                Head("Sound")
                info!!.audio.forEach { a -> Choice(a.label, null, a.index == (audioIdx ?: 0)) { onAudio(a.index, null) } }
            } else if (quality == null && sound.size > 1) item {
                Head("Sound")
                sound.forEachIndexed { i, g -> Choice(info?.audio?.getOrNull(i)?.label ?: name(g, "Track ${i + 1}"), if (g.isSupported) null else "Not supported", g.isSelected) { onAudio(i, g) } }
            }
            val text = tracks.groups.filter { it.type == MC.TRACK_TYPE_TEXT && it.isSupported }
            if (text.isNotEmpty()) item {
                Head("Subtitles")
                Choice("Off", null, !subsOn || text.none { it.isSelected }) { onSubtitle(null) }
                text.forEachIndexed { i, g -> Choice(name(g, "Subtitles ${i + 1}"), null, subsOn && g.isSelected) { onSubtitle(g) } }
            }
            item { Spacer(Modifier.height(10.dp)) }
        }
    }
}

@Composable
private fun OverlayIcon(icon: ImageVector, desc: String, size: Int = 40, onClick: () -> Unit) {
    Box(Modifier.size(size.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = Color.White, modifier = Modifier.size((size * 0.6).dp))
    }
}

@Composable
private fun VideoOverlay(
    c: Ctx, src: VideoSource, pos: Long, dur: Long, playing: Boolean, full: Boolean, subs: Boolean, speed: Float, chapter: Chapter?, loading: Boolean,
    onBack: () -> Unit, onCast: () -> Unit, onSubs: () -> Unit, onSpeed: () -> Unit, onToggle: () -> Unit, onSeekBy: (Long) -> Unit,
    onSeek: (Long) -> Unit, how: String, hasSubs: Boolean, onOptions: () -> Unit, onPip: () -> Unit, onFull: () -> Unit, onNext: (() -> Unit)?,
) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
        Row(Modifier.fillMaxWidth().padding(8.dp).align(Alignment.TopStart), verticalAlignment = Alignment.CenterVertically) {
            OverlayIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack)
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(src.title, style = T.ui(14.sp, 600), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Mono(listOfNotNull(resolutionLabel(src.width, src.height), if (src.subtitles.isNotEmpty()) "Subtitles" else null, if (src.origin == Origin.PHONE) "On this ${c.device}" else c.pcName).joinToString(" · "), style = T.metaMono, color = Color.White.copy(alpha = 0.7f))
            }
            OverlayIcon(Icons.Filled.Cast, "Cast", onClick = onCast)
            Box(Modifier.clickable(onClick = onOptions).padding(8.dp)) { Mono(how, color = Color.White) }
            if (hasSubs) Box(Modifier.clickable(onClick = onSubs).padding(8.dp)) { Mono(if (subs) "CC on" else "CC off", color = Color.White) }
            Box(Modifier.clickable(onClick = onSpeed).padding(8.dp)) { Mono("${if (speed % 1f == 0f) speed.toInt() else speed}×", color = Color.White) }
        }
        Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            OverlayIcon(Icons.Filled.Replay10, "Back 10 seconds", 48) { onSeekBy(-10_000) }
            Box(Modifier.size(72.dp).background(Color.White, CircleShape).clickable(onClick = onToggle), contentAlignment = Alignment.Center) {
                if (loading) Spinner(Modifier.size(34.dp), color = Color.Black)
                else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play/pause", tint = Color.Black, modifier = Modifier.size(40.dp))
            }
            OverlayIcon(Icons.Filled.Forward10, "Forward 10 seconds", 48) { onSeekBy(10_000) }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row {
                Mono(Fmt.dur(pos), color = Color.White, style = T.metaMono)
                chapter?.let { Mono(" · ${it.title}", color = Color.White.copy(alpha = 0.7f), style = T.metaMono, modifier = Modifier.weight(1f)) } ?: Spacer(Modifier.weight(1f))
                Mono(Fmt.dur(dur), color = Color.White, style = T.metaMono)
            }
            Box(
                Modifier.fillMaxWidth().height(22.dp)
                    .pointerInput(dur) { detectTapGestures { o -> if (dur > 0) onSeek((o.x / size.width * dur).toLong()) } }
                    .drawBehind {
                        val y = size.height / 2
                        drawRect(Color.White.copy(alpha = 0.3f), Offset(0f, y - 1.5f), Size(size.width, 3f))
                        val f = if (dur > 0) pos.toFloat() / dur else 0f
                        drawRect(C.Amber, Offset(0f, y - 1.5f), Size(size.width * f.coerceIn(0f, 1f), 3f))
                        src.chapters.forEach { ch -> if (dur > 0) drawRect(Color.White, Offset(size.width * ch.startMs / dur, y - 4f), Size(2f, 8f)) }
                        drawCircle(C.Amber, 6.dp.toPx(), Offset(size.width * f.coerceIn(0f, 1f), y))
                    },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                OverlayIcon(Icons.Filled.PictureInPictureAlt, "Picture in picture", onClick = onPip)
                if (onNext != null) OverlayIcon(Icons.Filled.SkipNext, "Next episode", onClick = onNext)
                Spacer(Modifier.weight(1f))
                OverlayIcon(if (full) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, if (full) "Exit full screen" else "Full screen", onClick = onFull)
            }
        }
    }
}

/** "Download Season 2 · 12 ep · 18.4 GB", or progress ("7 / 12 downloaded") once started. */
@Composable
private fun DownloadGroupBtn(c: Ctx, label: String, eps: List<Episode>, onDownload: () -> Unit) {
    val done = eps.count { c.dlState(it.id) is DlState.Done }
    val active = eps.count { val s = c.dlState(it.id); s is DlState.Queued || s is DlState.Running }
    val text = when {
        done == eps.size -> "$label · downloaded ✓"
        active > 0 || done > 0 -> "$label · $done / ${eps.size} downloaded"
        else -> "Download $label · ${eps.size} ep · ${Fmt.bytes(eps.sumOf { it.size })}"
    }
    OutlineBtn(text, icon = if (done == eps.size) null else Icons.Filled.Download, color = C.AmberText, border = C.AmberLine) {
        if (done == eps.size) return@OutlineBtn
        onDownload()
        c.toast("Downloading ${eps.size - done} episode${if (eps.size - done != 1) "s" else ""} · $label")
    }
}
