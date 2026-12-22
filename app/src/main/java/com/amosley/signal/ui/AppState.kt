package com.amosley.signal.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.amosley.signal.SignalApp
import com.amosley.signal.core.Track

enum class Section(val label: String) { HOME("Home"), DISCOVER("Discover"), MUSIC("Music"), MOVIES("Movies"), TV("TV Shows"), SETTINGS("Settings") }

enum class MusicTab(val label: String) {
    RECENT("Recently Added"), SONGS("Songs"), ALBUMS("Albums"), ARTISTS("Artists"), PLAYLISTS("Playlists"), VIDEOS("Music Videos"), STORE("Store")
}

enum class VideoKind { MOVIE, EPISODE, MUSIC_VIDEO }

/** Tabs of Movies and TV Shows, like Plex: rows of picks, the full grid, or by genre. */
enum class VideoTab(val label: String) { RECOMMENDED("Recommended"), BROWSE("Browse"), CATEGORIES("Categories") }

sealed interface Screen {
    data object Library : Screen
    data class Album(val key: String) : Screen
    /** A user playlist id, or [NEEDS_ARTIST] for the smart playlist. */
    data class Playlist(val id: String) : Screen
    data class Artist(val name: String) : Screen
    data class ShowPage(val id: String) : Screen
    data class MoviePage(val id: String) : Screen
    data class Video(val id: String, val kind: VideoKind, val showId: String? = null) : Screen
    data object Sync : Screen
    data object Activity : Screen
    data object Pair : Screen
    data object Search : Screen
    data object PhoneFolders : Screen
    data object Settings : Screen

    companion object {
        const val NEEDS_ARTIST = "smart:needs-artist"
        const val RECENT_PLAYLIST = "smart:recent"
        const val FAVORITES = "smart:favorites"
    }
}

sealed interface Sheet {
    data object NowPlaying : Sheet
    data object Queue : Sheet
    data class Edit(val trackId: String) : Sheet
    data object Batch : Sheet
    data object Import : Sheet
    data class Cast(val video: Boolean = false) : Sheet
    data class Actions(val trackId: String) : Sheet
    data class AddTo(val trackId: String) : Sheet
    data class NewPlaylist(val trackId: String? = null) : Sheet
    data class LyricsEditor(val trackId: String) : Sheet
    data object Equalizer : Sheet
    /** Import a playlist from an Apple Music link (or an exported file). */
    data class ImportPlaylist(val link: String? = null) : Sheet
    /** Pick or generate art for an album (key) or an artist (name). */
    data class Art(val album: String?, val artist: String?) : Sheet
    /** Search online details for a phone movie (movieId) or phone show (showKey = its id). */
    data class FixMatch(val movieId: String?, val showKey: String?) : Sheet
    /** Pick the right TMDB title for a movie or show on the PC (agent 1.0.70+). kind is "movie" or "tv". */
    data class PcFixMatch(val id: String, val kind: String, val title: String, val year: Int?) : Sheet
}

/** UI navigation state. Library data lives in the Repository; playback in PlayerHub. */
class AppState : ViewModel() {
    var section by mutableStateOf(Section.HOME)
    var tab by mutableStateOf(MusicTab.RECENT)
    /** The last page open in the Store tab, so switching tabs doesn't lose your place. */
    var storeUrl: String? = null
    /** Bumped to make the Store tab load [storeUrl] fresh (a "Find on Qobuz" link). */
    var storeNonce by mutableStateOf(0)
    /** AirPods mode last picked in Signal (LibrePods doesn't report it to other apps). */
    var airpodsMode by mutableStateOf<com.amosley.signal.playback.AirPodsControl.Mode?>(null)
    var movieTab by mutableStateOf(VideoTab.RECOMMENDED)
    var tvTab by mutableStateOf(VideoTab.RECOMMENDED)
    /** Genre picked under Categories (null = show the list of genres). */
    var movieGenre by mutableStateOf<String?>(null)
    var tvGenre by mutableStateOf<String?>(null)
    val stack = mutableStateListOf<Screen>(Screen.Library)
    var sheet by mutableStateOf<Sheet?>(null)
    /** Now Playing shows lyrics (or the cover when there are none); false shows the queue. */
    var showLyrics by mutableStateOf(true)
    /** Changes the order of Discover ("Shuffle again"). */
    var discoverSeed by mutableStateOf(0L)
    var query by mutableStateOf("")
    var toast by mutableStateOf<String?>(null)
    var season by mutableStateOf<Int?>(null)
    var stylePrompt by mutableStateOf("")
    var batchIdx = mutableStateOf(mapOf<String, Int>())
    var importIdx = mutableStateOf(mapOf<String, Int>())
    var pip by mutableStateOf(false)
    /** Unfolded: Now Playing open in the right pane (otherwise the library uses the full width). */
    var nowPlayingPane by mutableStateOf(false)
    /** Sonos rooms (uuid) grouped with the active Sonos output. */
    var sonosGroup by mutableStateOf(setOf<String>())
    var sonosVolume by mutableStateOf(30)
    /** Position to resume a video at after returning from the cast picker. */
    var videoPositionMs by mutableStateOf(0L)

    val screen: Screen get() = stack.last()

    /** Opens [url] in Music → Store, closing whatever page or sheet was on top. */
    fun openStore(url: String) {
        storeUrl = url
        storeNonce++
        sheet = null
        nowPlayingPane = false
        section = Section.MUSIC
        tab = MusicTab.STORE
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    fun push(s: Screen) {
        nowPlayingPane = false
        if (stack.last() != s) stack.add(s)
    }

    fun back(): Boolean {
        if (sheet != null) {
            sheet = null
            return true
        }
        if (nowPlayingPane) {
            nowPlayingPane = false
            return true
        }
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
            return true
        }
        if (section != Section.HOME) {
            section = Section.HOME
            return true
        }
        return false
    }

    fun goSection(s: Section) {
        section = s
        stack.clear()
        stack.add(if (s == Section.SETTINGS) Screen.Settings else Screen.Library)
    }

    fun openArtist(name: String?) {
        if (name == null) return
        sheet = null
        push(Screen.Artist(name))
    }

    fun playFrom(app: SignalApp, list: List<Track>, t: Track) {
        app.hub.playList(list, list.indexOfFirst { it.id == t.id }.coerceAtLeast(0))
    }
}
