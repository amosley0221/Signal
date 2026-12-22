package com.amosley.signal.data

import com.amosley.signal.core.ArtistSuggestion
import com.amosley.signal.core.Catalog
import com.amosley.signal.core.Library
import com.amosley.signal.core.LyricLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

val SignalJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    encodeDefaults = true
}

@Serializable data class AgentInfo(val name: String, val version: String? = null, val id: String, val plex: Boolean = false, val addresses: List<String> = emptyList())
@Serializable data class PairStart(val requestId: String, val code: String)
@Serializable data class PendingPair(val id: String, val code: String, val deviceName: String? = null, val ip: String? = null, val createdAt: Long = 0)
@Serializable data class PairStatus(val status: String, val token: String? = null)
@Serializable data class ApiLyrics(val lang: String? = null, val lines: List<LyricLine> = emptyList(), val translation: List<LyricLine>? = null, val synced: Boolean = true)
@Serializable data class ActivityItem(val id: String, val kind: String, val title: String, val detail: String? = null, val state: String, val progress: Double? = null)
@Serializable data class AgentUpdate(val current: String? = null, val latest: String? = null, val available: Boolean = false, val notes: String? = null)
@Serializable data class TagResult(val ok: Boolean = false, val mtime: Long? = null, val error: String? = null, val pcArtist: String? = null)
@Serializable data class MetadataSettings(val tmdb: Boolean = false, val plex: Boolean = false, val prefer: String = "plex", val ok: Boolean = true, val message: String? = null)
@Serializable data class MatchResult(val tmdbId: Long, val title: String, val year: Int? = null, val summary: String? = null, val posterUrl: String? = null)
/** What the PC knows about a video file and how it can convert it (GET /api/play/:id, agent 1.0.74+). */
@Serializable data class PlayInfo(
    val canConvert: Boolean = false, val webSafe: Boolean = false, val kbps: Int = 0, val hdr: Boolean = false,
    val audio: List<PlayAudio> = emptyList(), val qualities: List<PlayQuality> = emptyList(), val subtitles: List<com.amosley.signal.core.Subtitle> = emptyList(),
) {
    /** The best quality that is no larger than [max] ("720"), or the smallest there is. */
    fun atMost(max: String): PlayQuality? = qualities.firstOrNull { (it.id.toIntOrNull() ?: 0) <= (max.toIntOrNull() ?: Int.MAX_VALUE) } ?: qualities.lastOrNull()
}
@Serializable data class PlayAudio(val index: Int, val label: String, val language: String? = null)
@Serializable data class PlayQuality(val id: String, val label: String, val kbps: Int = 0)
@Serializable private data class MetadataBody(val tmdbKey: String? = null, val prefer: String? = null)
@Serializable private data class MatchBody(val tmdbId: Long?)
@Serializable private data class ApiSuggestion(val name: String, val why: String, val kind: String)
@Serializable private data class PairStartBody(val deviceName: String)
@Serializable private data class TagBody(val artist: String, val baseMtime: Long, val force: Boolean = false)
@Serializable private data class ProgressBody(val id: String, val positionMs: Long, val watched: Boolean)
@Serializable private data class LyricsBody(val lrc: String)
@Serializable private data class SuggestBody(val trackId: String, val prompt: String)

class AgentException(val code: Int, message: String) : IOException(message)

/** HTTP client for the Signal Agent running on the PC. See docs/API.md. */
class AgentClient(private val http: OkHttpClient) {
    private val jsonType = "application/json".toMediaType()

    private suspend fun call(base: String, path: String, token: String?, body: RequestBody? = null, timeoutSec: Long? = null): String =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(base.trimEnd('/') + path).apply {
                if (token != null) header("Authorization", "Bearer $token")
                if (body != null) post(body)
            }.build()
            val client = if (timeoutSec != null) http.newBuilder().callTimeout(timeoutSec, TimeUnit.SECONDS).build() else http
            client.newCall(req).execute().use { res -> res.bodyOrThrow() }
        }

    private fun Response.bodyOrThrow(): String {
        val text = body?.string().orEmpty()
        if (!isSuccessful && code != 409) throw AgentException(code, "HTTP $code ${text.take(200)}")
        return text
    }

    suspend fun info(base: String): AgentInfo = SignalJson.decodeFromString(call(base, "/api/info", null, timeoutSec = 10))

    suspend fun pairStart(base: String, deviceName: String): PairStart =
        SignalJson.decodeFromString(call(base, "/api/pair/start", null, SignalJson.encodeToString(PairStartBody.serializer(), PairStartBody(deviceName)).toRequestBody(jsonType)))

    suspend fun pairStatus(base: String, requestId: String): PairStatus =
        SignalJson.decodeFromString(call(base, "/api/pair/status/$requestId", null))

    /** Devices waiting to be paired; a paired phone can approve them (agent 1.0.64+). */
    suspend fun pendingPairs(base: String, token: String): List<PendingPair> = SignalJson.decodeFromString(call(base, "/api/pair/pending", token, timeoutSec = 10))
    suspend fun answerPair(base: String, token: String, id: String, approve: Boolean) {
        call(base, "/api/pair/$id/${if (approve) "approve" else "deny"}", token, "{}".toRequestBody(jsonType))
    }

    suspend fun libraries(base: String, token: String): List<Library> = SignalJson.decodeFromString(call(base, "/api/libraries", token))

    suspend fun catalog(base: String, token: String): Catalog = SignalJson.decodeFromString(call(base, "/api/catalog", token, timeoutSec = 120))

    suspend fun lyrics(base: String, token: String, id: String): ApiLyrics = SignalJson.decodeFromString(call(base, "/api/lyrics/$id", token))

    /** Self-update of the PC agent (agents older than 1.0.5 don't have this and return 404). */
    suspend fun updateInfo(base: String, token: String): AgentUpdate = SignalJson.decodeFromString(call(base, "/api/update", token))

    suspend fun startUpdate(base: String, token: String) { call(base, "/api/update", token, "{}".toRequestBody(jsonType)) }

    suspend fun saveLyrics(base: String, token: String, id: String, lrc: String) {
        call(base, "/api/lyrics/$id", token, SignalJson.encodeToString(LyricsBody.serializer(), LyricsBody(lrc)).toRequestBody(jsonType))
    }

    /** Movie & TV details settings (agent 1.0.70+; older agents return 404). */
    suspend fun metadata(base: String, token: String): MetadataSettings = SignalJson.decodeFromString(call(base, "/api/metadata", token, timeoutSec = 10))

    /** Saves the TMDB key and/or preference. A rejected key comes back with ok=false and a message. */
    suspend fun setMetadata(base: String, token: String, tmdbKey: String?, prefer: String?): MetadataSettings {
        val body = SignalJson.encodeToString(MetadataBody.serializer(), MetadataBody(tmdbKey, prefer)).toRequestBody(jsonType)
        return try {
            SignalJson.decodeFromString(call(base, "/api/metadata", token, body, timeoutSec = 30))
        } catch (e: AgentException) {
            if (e.code != 400) throw e
            val msg = Regex("\"message\"\\s*:\\s*\"([^\"]*)\"").find(e.message.orEmpty())?.groupValues?.get(1)
            MetadataSettings(ok = false, message = msg ?: "That key didn't work")
        }
    }

    /** "Fix match" search on TMDB through the agent. kind is "movie" or "tv". */
    suspend fun matchSearch(base: String, token: String, kind: String, query: String, year: Int?): List<MatchResult> {
        val url = (base.trimEnd('/') + "/api/match/search").toHttpUrl().newBuilder()
            .addQueryParameter("kind", kind).addQueryParameter("q", query)
            .apply { if (year != null) addQueryParameter("year", year.toString()) }.build()
        val text = withContext(Dispatchers.IO) {
            http.newBuilder().callTimeout(30, TimeUnit.SECONDS).build()
                .newCall(Request.Builder().url(url).header("Authorization", "Bearer $token").build())
                .execute().use { if (it.code == 409) throw AgentException(409, "Add a TMDB key in Settings → PC sync first") else it.bodyOrThrow() }
        }
        return SignalJson.decodeFromString(text)
    }

    /** Pins a movie or show to a TMDB id (null goes back to automatic). */
    suspend fun setMatch(base: String, token: String, id: String, tmdbId: Long?) {
        call(base, "/api/match/$id", token, SignalJson.encodeToString(MatchBody.serializer(), MatchBody(tmdbId)).toRequestBody(jsonType), timeoutSec = 30)
    }

    suspend fun playInfo(base: String, token: String, id: String): PlayInfo = SignalJson.decodeFromString(call(base, "/api/play/$id", token, timeoutSec = 60))

    suspend fun activity(base: String, token: String): List<ActivityItem> = SignalJson.decodeFromString(call(base, "/api/activity", token))

    suspend fun rescan(base: String, token: String) { call(base, "/api/rescan", token, "{}".toRequestBody(jsonType)) }

    /** POST /api/tags with any of title/artist/album/albumArtist/genre/year/track/disc. */
    suspend fun writeTags(base: String, token: String, id: String, fields: Map<String, String>, baseMtime: Long, force: Boolean): TagResult {
        val body = kotlinx.serialization.json.buildJsonObject {
            fields.forEach { (k, v) -> put(k, kotlinx.serialization.json.JsonPrimitive(v)) }
            put("baseMtime", kotlinx.serialization.json.JsonPrimitive(baseMtime))
            put("force", kotlinx.serialization.json.JsonPrimitive(force))
        }
        return SignalJson.decodeFromString(call(base, "/api/tags/$id", token, body.toString().toRequestBody(jsonType)))
    }

    /** POST /api/art/:trackId — album cover saved into the song's folder on the PC. */
    suspend fun uploadCover(base: String, token: String, trackId: String, jpeg: ByteArray) {
        call(base, "/api/art/$trackId", token, jpeg.toRequestBody("image/jpeg".toMediaType()))
    }

    suspend fun writeArtist(base: String, token: String, id: String, artist: String, baseMtime: Long, force: Boolean): TagResult =
        SignalJson.decodeFromString(call(base, "/api/tags/$id", token, SignalJson.encodeToString(TagBody.serializer(), TagBody(artist, baseMtime, force)).toRequestBody(jsonType)))

    suspend fun progress(base: String, token: String, id: String, positionMs: Long, watched: Boolean) {
        call(base, "/api/progress", token, SignalJson.encodeToString(ProgressBody.serializer(), ProgressBody(id, positionMs, watched)).toRequestBody(jsonType))
    }

    suspend fun suggest(base: String, token: String, trackId: String, prompt: String): List<ArtistSuggestion> =
        SignalJson.decodeFromString<List<ApiSuggestion>>(call(base, "/api/suggest-artists", token, SignalJson.encodeToString(SuggestBody.serializer(), SuggestBody(trackId, prompt)).toRequestBody(jsonType)))
            .map { ArtistSuggestion(it.name, it.why, it.kind) }

    suspend fun upload(base: String, token: String, libraryId: String, name: String, body: RequestBody) {
        val url = (base.trimEnd('/') + "/api/upload").toHttpUrl().newBuilder()
            .addQueryParameter("library", libraryId).addQueryParameter("name", name).build()
        withContext(Dispatchers.IO) {
            http.newBuilder().callTimeout(30, TimeUnit.MINUTES).build()
                .newCall(Request.Builder().url(url).header("Authorization", "Bearer $token").post(body).build())
                .execute().use { it.bodyOrThrow() }
        }
    }

    companion object {
        /** Media URLs carry the token as a query parameter so Cast / Sonos receivers can fetch them too. */
        fun mediaUrl(base: String, token: String, path: String): String {
            // Absolute URLs are artwork from online sources (Apple, TVmaze): never send them our token.
            if (path.startsWith("http://") || path.startsWith("https://")) return path
            val full = base.trimEnd('/') + path
            return full.toHttpUrl().newBuilder().addQueryParameter("token", token).build().toString()
        }
    }
}
