package com.amosley.signal.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amosley.signal.core.Fmt
import com.amosley.signal.core.Lrc
import com.amosley.signal.core.Lyrics
import com.amosley.signal.core.Origin
import com.amosley.signal.core.Quality
import com.amosley.signal.core.Track
import com.amosley.signal.data.LyricMode
import com.amosley.signal.ui.Ctx
import com.amosley.signal.ui.Sheet
import com.amosley.signal.ui.components.Art
import com.amosley.signal.ui.components.Mono
import com.amosley.signal.ui.theme.C
import com.amosley.signal.ui.theme.T
import java.util.Locale
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import androidx.core.view.WindowCompat
import com.amosley.signal.core.ArtTint
import com.amosley.signal.data.DlState
import com.amosley.signal.ui.components.artRequest
import com.amosley.signal.ui.theme.Shapes

@Composable
fun MiniPlayer(c: Ctx) {
    val t = c.player.current ?: return
    val progress = if (c.player.durationMs > 0) c.player.positionMs.toFloat() / c.player.durationMs else 0f
    // An accent-coloured card floating above the bottom bar (the tile look's "Playing" tile).
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .height(64.dp)
            .clip(com.amosley.signal.ui.theme.Shapes.card)
            .background(C.Amber)
            .drawBehind {
                val h = 3.dp.toPx()
                drawRect(C.OnAmber.copy(alpha = 0.18f), Offset(0f, size.height - h), Size(size.width, h))
                drawRect(C.OnAmber, Offset(0f, size.height - h), Size(size.width * progress.coerceIn(0f, 1f), h))
            }
            .clickable { c.st.sheet = Sheet.NowPlaying }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Art(t.albumKey + t.title, c.art(t), Modifier.size(48.dp), shape = com.amosley.signal.ui.theme.Shapes.box)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, style = T.ui(14.5.sp, 700), color = C.OnAmber, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val where = c.player.output?.let { " · $it" } ?: ""
            Text("${t.artist ?: "Unknown artist"}$where", style = T.ui(12.5.sp, 500), color = C.OnAmber.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable { c.hub.toggle() }, contentAlignment = Alignment.Center) {
            Icon(if (c.player.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play/pause", tint = C.OnAmber)
        }
        Box(Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable { c.hub.next() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.SkipNext, "Next", tint = C.OnAmber)
        }
    }
}

/** Colours on Now Playing: always light text, because the background is a deep tint of the cover in both themes. */
private object N {
    val Fg = Color.White
    val Muted = Color.White.copy(alpha = 0.72f)
    val Faint = Color.White.copy(alpha = 0.58f)
    val HairStrong = Color.White.copy(alpha = 0.26f)
    val Glass = Color.White.copy(alpha = 0.12f)
    val Amber get() = C.accent.fill
    val AmberText get() = C.accent.textDark
    val OnAmber get() = C.accent.on
}

/** Background for Now Playing: a deep gradient in the cover's main colour. */
@Composable
private fun coverTint(c: Ctx, t: Track): Brush {
    val context = LocalContext.current
    val model = c.art(t)
    // Until the cover is read (or without one): the hue of the generated placeholder art.
    val fallback = kotlin.math.abs((t.albumKey + t.title).hashCode()) % 360f to 0.5f
    val hs by produceState(fallback, model, t.albumKey) {
        value = model?.let { m ->
            runCatching {
                val d = coil.Coil.imageLoader(context).execute(artRequest(context, m).size(48).allowHardware(false).memoryCacheKey(null as String?).build()).drawable
                val bmp = (d as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return@runCatching null
                val px = IntArray(bmp.width * bmp.height)
                bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                ArtTint.of(px)
            }.getOrNull()
        } ?: fallback
    }
    val top by animateColorAsState(Color.hsv(hs.first, hs.second, 0.40f), tween(600), label = "tint1")
    val bottom by animateColorAsState(Color.hsv(hs.first, hs.second, 0.13f), tween(600), label = "tint2")
    return Brush.verticalGradient(listOf(top, bottom))
}

/**
 * Now Playing — full-screen sheet when folded, a tile in the right pane when unfolded.
 * Lyrics fill it when the song has them, otherwise the cover; the controls sit in a glass bar at the bottom.
 */
@Composable
fun NowPlayingContent(c: Ctx, pane: Boolean) {
    val t = c.player.current
    val insets = if (pane) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars)
    if (t == null) {
        Column(Modifier.fillMaxSize().background(C.Bg).then(insets).padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Mono("Nothing playing", color = C.Faint)
            Spacer(Modifier.height(8.dp))
            Text("Pick a song from the library", style = T.ui(15.sp), color = C.Muted)
        }
        return
    }
    // The tint is dark in light mode too, so the clock and battery need light icons while it covers the screen.
    if (!pane) {
        val view = LocalView.current
        DisposableEffect(C.isLight) {
            val ctl = view.context.findActivity()?.window?.let { WindowCompat.getInsetsController(it, view) }
            ctl?.isAppearanceLightStatusBars = false
            ctl?.isAppearanceLightNavigationBars = false
            onDispose { ctl?.isAppearanceLightStatusBars = C.isLight; ctl?.isAppearanceLightNavigationBars = C.isLight }
        }
    }
    val loaded by c.repo.lyricsLoaded.collectAsState()
    val cachedNow = loaded[t.id]
    // Re-fetch when the song changes or its lyrics are cleared (e.g. after removing your own lyrics).
    val fetched by produceState<Lyrics?>(cachedNow, t.id, cachedNow == null) { value = cachedNow ?: c.repo.lyrics(t) }
    val lyrics = cachedNow ?: fetched
    val frame = if (pane) Modifier.fillMaxSize().padding(start = 4.dp, end = 12.dp, top = 12.dp, bottom = 12.dp).clip(Shapes.tile) else Modifier.fillMaxSize()
    CompositionLocalProvider(LocalContentColor provides N.Fg) {
        Column(frame.background(coverTint(c, t)).then(insets).padding(horizontal = 16.dp)) {
            // Song, with the way out on the left
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(N.Glass).clickable { if (pane) c.st.nowPlayingPane = false else c.st.sheet = null }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.KeyboardArrowDown, "Close")
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = T.ui(18.sp, 700, (-0.01).em), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        t.artist ?: "Unknown artist · tap to add", style = T.ui(14.sp, 500), color = if (t.artist == null) N.AmberText else N.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { if (t.artist != null) c.st.openArtist(t.artist) else c.st.sheet = Sheet.Edit(t.id) },
                    )
                }
                val fav = c.isFavorite(t.id)
                Box(Modifier.size(44.dp).clip(CircleShape).clickable { c.toggleFavorite(t) }, contentAlignment = Alignment.Center) {
                    Icon(if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (fav) "Remove from Favorites" else "Add to Favorites", tint = if (fav) N.Amber else N.Fg)
                }
                Box(Modifier.size(44.dp).clip(CircleShape).clickable { c.st.sheet = Sheet.Actions(t.id) }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.MoreHoriz, "More") }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    !c.st.showLyrics -> UpNextList(c)
                    lyrics != null && lyrics.lines.isNotEmpty() -> LyricsView(c, t, lyrics)
                    else -> CoverView(c, t, lyrics)
                }
            }
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().clip(Shapes.tile).background(N.Glass).padding(horizontal = 16.dp, vertical = 14.dp)) {
                Waveform(c.player.positionMs, c.player.durationMs, t.id) { c.hub.seekTo(it) }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Mono(Fmt.dur(c.player.positionMs), style = T.metaMono, color = N.Muted)
                    Text(
                        listOfNotNull(t.container, t.bitsLabel ?: t.quality.label.takeIf { t.quality != Quality.LOSSY }).joinToString(" · "),
                        style = T.ui(11.5.sp, 600), color = N.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    Mono("-" + Fmt.dur((c.player.durationMs - c.player.positionMs).coerceAtLeast(0)), style = T.metaMono, color = N.Muted)
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Box(Modifier.size(56.dp).clip(CircleShape).clickable { c.hub.prev() }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.SkipPrevious, "Previous", Modifier.size(34.dp)) }
                    Spacer(Modifier.width(18.dp))
                    Box(Modifier.size(66.dp).clip(CircleShape).background(N.Amber).clickable { c.hub.toggle() }, contentAlignment = Alignment.Center) {
                        Icon(if (c.player.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play/pause", tint = N.OnAmber, modifier = Modifier.size(36.dp))
                    }
                    Spacer(Modifier.width(18.dp))
                    Box(Modifier.size(56.dp).clip(CircleShape).clickable { c.hub.next() }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.SkipNext, "Next", Modifier.size(34.dp)) }
                }
                Row(Modifier.fillMaxWidth()) {
                    val each = Modifier.weight(1f)
                    BarAction(if (c.st.showLyrics) Icons.AutoMirrored.Filled.QueueMusic else Icons.Filled.Lyrics, if (c.st.showLyrics) "Up next" else "Lyrics", false, each) { c.st.showLyrics = !c.st.showLyrics }
                    BarAction(Icons.Filled.Speaker, c.player.output ?: "Speaker", c.player.output != null, each) { c.st.sheet = Sheet.Cast() }
                    BarAction(Icons.Filled.GraphicEq, "EQ", c.settings.eq.enabled, each) { c.st.sheet = Sheet.Equalizer }
                    BarAction(Icons.Filled.Edit, "Edit", false, each) { c.st.sheet = Sheet.Edit(t.id) }
                    if (t.origin == Origin.PC) {
                        val dls = c.repo.downloads
                        when (val d = c.dlState(t.id)) {
                            is DlState.Done -> BarAction(Icons.Filled.CheckCircle, "On ${c.device}", true, each) { dls.remove(t.id); c.toast("Removed download") }
                            is DlState.Running -> BarAction(Icons.Filled.Download, "${(d.progress * 100).toInt()}%", true, each) { dls.cancel(t.id) }
                            is DlState.Queued -> BarAction(Icons.Filled.Download, "Queued", true, each) { dls.cancel(t.id) }
                            is DlState.Failed -> BarAction(Icons.Filled.Download, "Retry", true, each) { dls.retry(t.id) }
                            else -> BarAction(Icons.Filled.Download, "Download", false, each) { c.repo.download(t) }
                        }
                    }
                }
                AirPodsModes(c)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun BarAction(icon: ImageVector, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(Shapes.box).clickable(onClick = onClick).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = if (on) N.AmberText else N.Fg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, style = T.ui(11.sp, 600), color = if (on) N.AmberText else N.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The cover, large, for songs without lyrics (with a way to add them). */
@Composable
private fun CoverView(c: Ctx, t: Track, lyrics: Lyrics?) {
    val msg = when {
        lyrics == null && t.origin == Origin.PC && !c.status.reachable -> "Lyrics load when ${c.pcName} is reachable"
        lyrics == null -> ""
        lyrics.source == "lrclib-instrumental" || t.genres.any { it.equals("instrumental", true) } -> "Instrumental"
        t.artist == null -> "No lyrics · add an artist so Signal can look them up"
        !c.settings.onlineLyrics -> "No lyrics · online lookup is off in Settings"
        else -> "No lyrics found"
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f, fill = false).aspectRatio(1f, matchHeightConstraintsFirst = false).padding(8.dp)) {
            Art(t.albumKey + t.title, c.art(t), Modifier.fillMaxSize(), shape = Shapes.tile)
        }
        Spacer(Modifier.height(10.dp))
        t.album?.let { Text(it, style = T.ui(14.sp, 500), color = N.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Row(Modifier.height(34.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(msg, style = T.ui(13.sp), color = N.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (lyrics != null) {
                Spacer(Modifier.width(10.dp))
                Text("Add lyrics", style = T.ui(13.sp, 600), color = N.AmberText, modifier = Modifier.clickable { c.st.sheet = Sheet.LyricsEditor(t.id) }.padding(vertical = 6.dp))
            }
        }
    }
}

/** Listening mode buttons while Bluetooth headphones are connected and LibrePods is installed. */
@Composable
private fun AirPodsModes(c: Ctx) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val installed = remember { com.amosley.signal.playback.AirPodsControl.installed(context) }
    if (!installed) return
    var phones by remember { mutableStateOf(com.amosley.signal.playback.AirPodsControl.headphones(context)) }
    DisposableEffect(Unit) {
        val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
        val cb = object : android.media.AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>?) { phones = com.amosley.signal.playback.AirPodsControl.headphones(context) }
            override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>?) { phones = com.amosley.signal.playback.AirPodsControl.headphones(context) }
        }
        am.registerAudioDeviceCallback(cb, null)
        onDispose { am.unregisterAudioDeviceCallback(cb) }
    }
    val name = phones ?: return
    if (c.player.output != null) return
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Mono(name, style = T.metaMono, color = N.Faint)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            com.amosley.signal.playback.AirPodsControl.Mode.entries.forEach { m ->
                val on = c.st.airpodsMode == m
                Box(
                    Modifier.weight(1f).height(34.dp).clip(com.amosley.signal.ui.theme.Shapes.pill).background(if (on) N.Amber else Color.Transparent).border(1.dp, if (on) N.Amber else N.HairStrong, com.amosley.signal.ui.theme.Shapes.pill)
                        .clickable {
                            com.amosley.signal.playback.AirPodsControl.setMode(context, m)
                            c.st.airpodsMode = m
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (m == com.amosley.signal.playback.AirPodsControl.Mode.NOISE_CANCELLATION) "Noise Cancel" else m.label,
                        style = T.mono(10.sp, 600, 0.04.sp), color = if (on) N.OnAmber else N.Fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Waveform-style scrubber: 2 px bars every 5 px, played part amber; tap or drag to seek. */
@Composable
fun Waveform(positionMs: Long, durationMs: Long, seed: String, onSeek: (Long) -> Unit) {
    var dragFrac by remember { mutableStateOf<Float?>(null) }
    val heights = remember(seed) {
        val r = java.util.Random(seed.hashCode().toLong())
        FloatArray(400) { 0.3f + r.nextFloat() * 0.7f }
    }
    val frac = dragFrac ?: if (durationMs > 0) positionMs.toFloat() / durationMs else 0f
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(32.dp)
            .pointerInput(durationMs) {
                detectTapGestures { o -> if (durationMs > 0) onSeek((o.x / size.width * durationMs).toLong().coerceIn(0, durationMs)) }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragEnd = { dragFrac?.let { f -> onSeek((f * durationMs).toLong()) }; dragFrac = null },
                    onDragCancel = { dragFrac = null },
                ) { change, _ -> dragFrac = (change.position.x / size.width).coerceIn(0f, 1f) }
            },
    ) {
        val step = 5.dp.toPx()
        val w = 2.dp.toPx()
        var x = 0f
        var i = 0
        while (x < size.width) {
            val h = size.height * heights[i % heights.size]
            val played = x / size.width <= frac
            drawRect(if (played) N.Amber else N.Fg.copy(alpha = 0.32f), Offset(x, (size.height - h) / 2), Size(w, h))
            x += step
            i++
        }
    }
}

@Composable
private fun UpNextList(c: Ctx) {
    val next = c.player.upNext
    if (next.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Mono("Queue is empty · use ⋯ on any song → play next", color = N.Faint) }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                Mono("Up next", color = N.Muted)
                Spacer(Modifier.weight(1f))
                Mono(if (c.player.shuffle) "Shuffle on" else "", color = N.AmberText)
            }
        }
        itemsIndexed(next.take(50), key = { i, t -> "un-$i-${t.id}" }) { i, t ->
            Row(Modifier.fillMaxWidth().clickable { c.hub.jumpTo(i) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("%02d".format(i + 1), style = T.mono(11.sp, 500, 0.sp), color = N.Faint, modifier = Modifier.width(28.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = T.ui(14.5.sp, 500), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Mono("${t.artist ?: "Unknown artist"} · ${t.quality.label}", style = T.metaMono, color = N.Faint)
                }
                Text(Fmt.dur(t.durationMs), style = T.mono(11.sp, 500, 0.sp), color = N.Faint)
            }
        }
    }
}

private fun langName(code: String?): String = code?.let { Locale(it).getDisplayLanguage(Locale.ENGLISH).ifEmpty { it } } ?: "Original"

@Composable
private fun LyricsView(c: Ctx, t: Track, lyrics: Lyrics) {
    val mode = c.settings.lyricMode
    val foreign = lyrics.hasTranslation
    val active = if (lyrics.synced) Lrc.activeIndex(lyrics.lines, c.player.positionMs / 1000.0) else -1
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (foreign) {
                // Mixed songs (mostly English with a verse in another language) show "Original".
                val code = lyrics.lang?.takeIf { it != "en" }?.uppercase() ?: "Orig"
                Row(Modifier.clip(Shapes.pill).background(N.Glass)) {
                    listOf(LyricMode.ORIG to code, LyricMode.BOTH to "$code + EN", LyricMode.TRANS to "EN").forEach { (m, label) ->
                        Box(
                            Modifier.clip(Shapes.pill).background(if (mode == m) N.Amber else Color.Transparent).clickable { c.repo.updateSettings { it.copy(lyricMode = m) } }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) { Text(label, style = T.ui(12.sp, 600), color = if (mode == m) N.OnAmber else N.Muted) }
                    }
                }
                Spacer(Modifier.width(10.dp))
            }
            Text(
                listOfNotNull(
                    if (lyrics.source == "user") "Your lyrics" else null,
                    if (!lyrics.synced) "Not time-synced" else null,
                    if (!foreign) null else if (lyrics.lang == "en" || lyrics.lang == null) "Some lines translated" else langName(lyrics.lang),
                ).joinToString(" · "),
                style = T.ui(12.sp), color = N.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            val busy = t.id in c.repo.translating.collectAsState().value
            if (busy) Text("Translating…", style = T.ui(12.5.sp), color = N.Faint, modifier = Modifier.padding(6.dp))
            else if (!lyrics.hasTranslation && lyrics.source != "user") {
                Text("Translate", style = T.ui(12.5.sp, 600), color = N.AmberText, modifier = Modifier.clickable { c.repo.translateNow(t) }.padding(6.dp))
            }
            Text(if (lyrics.synced) "Edit" else "Sync", style = T.ui(12.5.sp, 600), color = N.AmberText,
                modifier = Modifier.clickable { c.st.sheet = Sheet.LyricsEditor(t.id) }.padding(6.dp))
        }
        Spacer(Modifier.height(4.dp))
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val h = maxHeight
            // Keep the current line in the middle, however many lines it wraps to (and its translation).
            LaunchedEffect(active, h) {
                if (active < 0) return@LaunchedEffect
                fun centreDelta(): Float? {
                    val info = listState.layoutInfo
                    val item = info.visibleItemsInfo.firstOrNull { it.index == active } ?: return null
                    return (item.offset + item.size / 2f) - (info.viewportStartOffset + info.viewportEndOffset) / 2f
                }
                if (centreDelta() == null) listState.scrollToItem(active)
                centreDelta()?.let { listState.animateScrollBy(it) }
            }
            LazyColumn(state = listState, contentPadding = PaddingValues(top = h * 0.5f, bottom = h * 0.5f), modifier = Modifier.fillMaxSize()) {
                itemsIndexed(lyrics.lines, key = { i, _ -> "ly-$i" }) { i, line ->
                    val target = when {
                        !lyrics.synced -> 0.9f
                        i == active -> 1f
                        i < active -> 0.42f
                        else -> 0.55f
                    }
                    val a by animateFloatAsState(target, tween(400), label = "ly")
                    // English-only view: translated lines in English, lines already in English as they are.
                    val showOrig = !foreign || mode != LyricMode.TRANS || line.tr == null
                    val showTr = foreign && mode != LyricMode.ORIG && line.tr != null
                    Column(
                        Modifier.fillMaxWidth().alpha(a).clickable(enabled = lyrics.synced) {
                            c.hub.seekTo((line.t * 1000).toLong())
                            if (!c.player.playing) c.hub.toggle()
                        }.padding(vertical = 11.dp),
                    ) {
                        if (showOrig) Text(line.text, style = T.lyric)
                        if (showTr) Text(line.tr!!, style = if (showOrig) T.lyricTr else T.lyric, color = if (showOrig) N.Fg.copy(alpha = 0.8f) else N.Fg, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
        }
    }
}
