package com.sona.player.lyrics.network

import android.util.Base64
import com.sona.player.lyrics.model.LyricSource
import com.sona.player.lyrics.parser.EnhancedLrcFormats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ProviderLyricsResult(
    val source: LyricSource,
    val lrcContent: String,
    val isWordSynced: Boolean
)

/**
 * Fetches synced and word-by-word (enhanced LRC) lyrics from NetEase Cloud Music, Kugou, and QQ Music.
 * Failures are swallowed per-provider so the caller can cleanly fall through to the next source.
 */
class OnlineLyricsProviders(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
) {
    /**
     * Queries NetEase → Kugou → QQ Music, returning immediately on the first word-by-word match,
     * or falling back to the first line-synced match if none had word timings.
     */
    suspend fun fetchBest(
        trackName: String,
        artistName: String,
        durationMs: Long
    ): ProviderLyricsResult? = withContext(Dispatchers.IO) {
        val query = listOf(trackName, artistName)
            .filter { it.isNotBlank() && it != "Unknown Artist" }
            .joinToString(" ")
            .trim()
        if (query.isEmpty()) return@withContext null

        var lineFallback: ProviderLyricsResult? = null
        val providers = listOf<() -> ProviderLyricsResult?>(
            { fetchNetease(query) },
            { fetchKugou(query, durationMs) },
            { fetchQqMusic(query) }
        )

        for (provider in providers) {
            val result = runCatching { provider() }.getOrNull() ?: continue
            if (result.isWordSynced) return@withContext result
            if (lineFallback == null) lineFallback = result
        }
        lineFallback
    }

    /** Queries NetEase, Kugou, and QQ Music in parallel for manual search results. */
    suspend fun searchAll(query: String): List<LrclibResponse> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        listOf(
            async { runCatching { searchNetease(trimmed) }.getOrDefault(emptyList()) },
            async { runCatching { searchKugou(trimmed) }.getOrDefault(emptyList()) },
            async { runCatching { searchQqMusic(trimmed) }.getOrDefault(emptyList()) }
        ).awaitAll().flatten()
    }

    private fun searchNetease(query: String): List<LrclibResponse> {
        val searchUrl = "https://music.163.com/api/search/get/web".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("s", query)
            ?.addQueryParameter("type", "1")
            ?.addQueryParameter("limit", "2")
            ?.build() ?: return emptyList()
        val searchBody = executeGet(searchUrl.toString(), referer = "https://music.163.com/") ?: return emptyList()
        val songs = JSONObject(searchBody).optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        val results = mutableListOf<LrclibResponse>()
        for (i in 0 until songs.length()) {
            val obj = songs.optJSONObject(i) ?: continue
            val songId = obj.optLong("id", -1L).takeIf { it > 0L } ?: continue
            val title = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
            val artist = obj.optJSONArray("artists")?.optJSONObject(0)?.optString("name").orEmpty()
            val album = obj.optJSONObject("album")?.optString("name")?.takeIf { it.isNotBlank() }
            val durSec = obj.optLong("duration", 0L) / 1000.0
            val lyric = fetchNeteaseById(songId) ?: continue
            results.add(
                LrclibResponse(
                    id = -1_000_000_000L - songId,
                    trackName = title,
                    artistName = artist,
                    albumName = album,
                    durationSeconds = durSec,
                    instrumental = false,
                    plainLyrics = if (lyric.isWordSynced) null else lyric.lrcContent,
                    syncedLyrics = lyric.lrcContent,
                    source = LyricSource.NETEASE,
                    isWordSynced = lyric.isWordSynced
                )
            )
        }
        return results
    }

    private fun searchKugou(query: String): List<LrclibResponse> {
        val searchUrl = "https://lyrics.kugou.com/search".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("ver", "1")
            ?.addQueryParameter("man", "yes")
            ?.addQueryParameter("client", "pc")
            ?.addQueryParameter("keyword", query)
            ?.build() ?: return emptyList()
        val searchBody = executeGet(searchUrl.toString()) ?: return emptyList()
        val candidates = JSONObject(searchBody).optJSONArray("candidates") ?: return emptyList()
        val results = mutableListOf<LrclibResponse>()
        for (i in 0 until minOf(2, candidates.length())) {
            val best = candidates.optJSONObject(i) ?: continue
            val id = best.optString("id").takeIf { it.isNotBlank() } ?: continue
            val accessKey = best.optString("accesskey").takeIf { it.isNotBlank() } ?: continue
            val title = best.optString("song").ifBlank { query }
            val artist = best.optString("singer")
            val durSec = best.optLong("duration", 0L) / 1000.0
            val lyric = downloadKugouKrc(id, accessKey) ?: continue
            results.add(
                LrclibResponse(
                    id = -2_000_000_000L - (id.hashCode().toLong() and 0x7FFFFFFFL),
                    trackName = title,
                    artistName = artist,
                    albumName = null,
                    durationSeconds = durSec,
                    instrumental = false,
                    plainLyrics = null,
                    syncedLyrics = lyric.lrcContent,
                    source = LyricSource.KUGOU,
                    isWordSynced = true
                )
            )
        }
        return results
    }

    private fun searchQqMusic(query: String): List<LrclibResponse> {
        val searchUrl = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("p", "1")
            ?.addQueryParameter("n", "2")
            ?.addQueryParameter("w", query)
            ?.addQueryParameter("format", "json")
            ?.build() ?: return emptyList()
        val searchBody = executeGet(searchUrl.toString(), referer = "https://y.qq.com/") ?: return emptyList()
        val list = JSONObject(searchBody)
            .optJSONObject("data")
            ?.optJSONObject("song")
            ?.optJSONArray("list") ?: return emptyList()
        val results = mutableListOf<LrclibResponse>()
        for (i in 0 until list.length()) {
            val obj = list.optJSONObject(i) ?: continue
            val songMid = obj.optString("songmid").takeIf { it.isNotBlank() } ?: continue
            val title = obj.optString("songname").ifBlank { query }
            val artist = obj.optJSONArray("singer")?.optJSONObject(0)?.optString("name").orEmpty()
            val album = obj.optString("albumname").takeIf { it.isNotBlank() }
            val durSec = obj.optDouble("interval", 0.0)
            val lyric = fetchQqByMid(songMid) ?: continue
            results.add(
                LrclibResponse(
                    id = -3_000_000_000L - (songMid.hashCode().toLong() and 0x7FFFFFFFL),
                    trackName = title,
                    artistName = artist,
                    albumName = album,
                    durationSeconds = durSec,
                    instrumental = false,
                    plainLyrics = if (lyric.isWordSynced) null else lyric.lrcContent,
                    syncedLyrics = lyric.lrcContent,
                    source = LyricSource.QQ_MUSIC,
                    isWordSynced = lyric.isWordSynced
                )
            )
        }
        return results
    }

    private fun fetchNetease(query: String): ProviderLyricsResult? {
        val searchUrl = "https://music.163.com/api/search/get/web".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("s", query)
            ?.addQueryParameter("type", "1")
            ?.addQueryParameter("limit", "3")
            ?.build() ?: return null
        val searchBody = executeGet(searchUrl.toString(), referer = "https://music.163.com/") ?: return null
        val songs = JSONObject(searchBody).optJSONObject("result")?.optJSONArray("songs") ?: return null
        val songId = songs.optJSONObject(0)?.optLong("id", -1L)?.takeIf { it > 0L } ?: return null
        return fetchNeteaseById(songId)
    }

    private fun fetchNeteaseById(songId: Long): ProviderLyricsResult? {

        val lyricUrl = "https://music.163.com/api/song/lyric".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("id", songId.toString())
            ?.addQueryParameter("lv", "1")
            ?.addQueryParameter("yv", "1")
            ?.build() ?: return null
        val lyricBody = executeGet(lyricUrl.toString(), referer = "https://music.163.com/") ?: return null
        val json = JSONObject(lyricBody)

        val yrcRaw = json.optJSONObject("yrc")?.optString("lyric")?.takeIf { it.isNotBlank() }
        if (yrcRaw != null) {
            val elrc = EnhancedLrcFormats.neteaseYrcToElrc(yrcRaw)
            if (elrc != null) {
                return ProviderLyricsResult(LyricSource.NETEASE, elrc, isWordSynced = true)
            }
        }
        val lrcRaw = json.optJSONObject("lrc")?.optString("lyric")?.takeIf { it.isNotBlank() } ?: return null
        return ProviderLyricsResult(LyricSource.NETEASE, lrcRaw, isWordSynced = false)
    }

    private fun fetchKugou(query: String, durationMs: Long): ProviderLyricsResult? {
        val searchUrl = "https://lyrics.kugou.com/search".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("ver", "1")
            ?.addQueryParameter("man", "yes")
            ?.addQueryParameter("client", "pc")
            ?.addQueryParameter("keyword", query)
            ?.apply {
                if (durationMs > 0L) addQueryParameter("duration", durationMs.toString())
            }
            ?.build() ?: return null
        val searchBody = executeGet(searchUrl.toString()) ?: return null
        val candidates = JSONObject(searchBody).optJSONArray("candidates") ?: return null
        val best = candidates.optJSONObject(0) ?: return null
        val id = best.optString("id").takeIf { it.isNotBlank() } ?: return null
        val accessKey = best.optString("accesskey").takeIf { it.isNotBlank() } ?: return null
        return downloadKugouKrc(id, accessKey)
    }

    private fun downloadKugouKrc(id: String, accessKey: String): ProviderLyricsResult? {

        val downloadUrl = "https://lyrics.kugou.com/download".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("ver", "1")
            ?.addQueryParameter("client", "pc")
            ?.addQueryParameter("id", id)
            ?.addQueryParameter("accesskey", accessKey)
            ?.addQueryParameter("fmt", "krc")
            ?.addQueryParameter("charset", "utf8")
            ?.build() ?: return null
        val downloadBody = executeGet(downloadUrl.toString()) ?: return null
        val contentBase64 = JSONObject(downloadBody).optString("content").takeIf { it.isNotBlank() } ?: return null
        val rawBytes = runCatching { Base64.decode(contentBase64, Base64.DEFAULT) }.getOrNull() ?: return null
        val decodedKrc = EnhancedLrcFormats.decodeKugouKrcBytes(rawBytes) ?: return null
        val elrc = EnhancedLrcFormats.kugouKrcToElrc(decodedKrc) ?: return null
        return ProviderLyricsResult(LyricSource.KUGOU, elrc, isWordSynced = true)
    }

    private fun fetchQqMusic(query: String): ProviderLyricsResult? {
        val searchUrl = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("p", "1")
            ?.addQueryParameter("n", "3")
            ?.addQueryParameter("w", query)
            ?.addQueryParameter("format", "json")
            ?.build() ?: return null
        val searchBody = executeGet(searchUrl.toString(), referer = "https://y.qq.com/") ?: return null
        val list = JSONObject(searchBody)
            .optJSONObject("data")
            ?.optJSONObject("song")
            ?.optJSONArray("list") ?: return null
        val songMid = list.optJSONObject(0)?.optString("songmid")?.takeIf { it.isNotBlank() } ?: return null
        return fetchQqByMid(songMid)
    }

    private fun fetchQqByMid(songMid: String): ProviderLyricsResult? {

        val lyricUrl = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("songmid", songMid)
            ?.addQueryParameter("format", "json")
            ?.addQueryParameter("nobase64", "0")
            ?.build() ?: return null
        val lyricBody = executeGet(lyricUrl.toString(), referer = "https://y.qq.com/") ?: return null
        val lyricBase64 = JSONObject(lyricBody).optString("lyric").takeIf { it.isNotBlank() } ?: return null
        val decoded = runCatching {
            String(Base64.decode(lyricBase64, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null

        val elrc = EnhancedLrcFormats.qqQrcToElrc(decoded)
        return if (elrc != null) {
            ProviderLyricsResult(LyricSource.QQ_MUSIC, elrc, isWordSynced = true)
        } else {
            ProviderLyricsResult(LyricSource.QQ_MUSIC, decoded, isWordSynced = false)
        }
    }

    private fun executeGet(url: String, referer: String? = null): String? {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Android) SonaMusicPlayer/1.0")
            .get()
        if (referer != null) builder.header("Referer", referer)
        return try {
            client.newCall(builder.build()).execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
