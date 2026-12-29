package com.kendi.iptvtv.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

const val USER_AGENT = "IPTVSmartersPlayer"

/** Xtream Codes "player_api.php" istemcisi. */
class XtreamApi(
    private val http: OkHttpClient,
    account: Account,
    private val liveFormat: String,
) {
    private val base = account.server.trimEnd('/')
    private val user = account.username
    private val pass = account.password

    /** Sunucunun saat dilimi: arşiv adreslerindeki saat bu dilimde yazılır. */
    var serverTimeZone: TimeZone = TimeZone.getDefault()
        private set

    private fun apiUrl(params: String = ""): String =
        "$base/player_api.php?username=${enc(user)}&password=${enc(pass)}$params"

    private suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                when (resp.code) {
                    401, 403 -> throw IOException("Erişim reddedildi (HTTP ${resp.code}). Kullanıcı adı/şifre veya hesap durumu hatalı olabilir.")
                    else -> throw IOException("Sunucu hatası: HTTP ${resp.code}")
                }
            }
            resp.body?.string() ?: ""
        }
    }

    private suspend fun fetchArray(params: String): JSONArray {
        val text = fetch(apiUrl(params)).trim()
        return if (text.startsWith("[")) JSONArray(text) else JSONArray()
    }

    suspend fun authenticate(): UserInfo {
        val text = fetch(apiUrl()).trim()
        if (!text.startsWith("{")) throw IOException("Sunucu yanıtı geçersiz. Sunucu adresini kontrol edin.")
        val root = JSONObject(text)
        val ui = root.optJSONObject("user_info") ?: throw IOException("Sunucu yanıtı geçersiz (user_info yok).")
        if (ui.str("auth") == "0") throw IOException("Kullanıcı adı veya şifre hatalı.")
        root.optJSONObject("server_info")?.str("timezone")?.let { id ->
            val tz = TimeZone.getTimeZone(id)
            if (tz.id == id) serverTimeZone = tz
        }
        val status = ui.str("status")
        if (status != null && !status.equals("Active", ignoreCase = true)) {
            throw IOException("Hesap durumu: $status")
        }
        return UserInfo(
            status = status,
            expDate = ui.str("exp_date")?.toLongOrNull()?.times(1000),
            maxConnections = ui.str("max_connections"),
            activeConnections = ui.str("active_cons"),
        )
    }

    // ---------- Kategoriler ----------
    private fun parseCategories(arr: JSONArray): List<Category> = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.str("category_id") ?: continue
            add(Category(id, o.str("category_name") ?: "Kategori"))
        }
    }

    suspend fun liveCategories() = parseCategories(fetchArray("&action=get_live_categories"))
    suspend fun vodCategories() = parseCategories(fetchArray("&action=get_vod_categories"))
    suspend fun seriesCategories() = parseCategories(fetchArray("&action=get_series_categories"))

    // ---------- Canlı ----------
    suspend fun liveStreams(): List<LiveChannel> {
        val arr = fetchArray("&action=get_live_streams")
        val list = ArrayList<LiveChannel>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.str("stream_id") ?: continue
            list += LiveChannel(
                id = id,
                num = o.str("num")?.toIntOrNull() ?: (i + 1),
                name = o.str("name") ?: "Kanal $id",
                logo = o.str("stream_icon"),
                categoryId = o.str("category_id") ?: "",
                epgId = o.str("epg_channel_id"),
                url = "$base/live/$user/$pass/$id.$liveFormat",
                archive = o.str("tv_archive") == "1",
                archiveDays = o.str("tv_archive_duration")?.toIntOrNull() ?: 0,
            )
        }
        return list
    }

    // ---------- Filmler ----------
    suspend fun vodStreams(): List<Movie> {
        val arr = fetchArray("&action=get_vod_streams")
        val list = ArrayList<Movie>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.str("stream_id") ?: continue
            val ext = o.str("container_extension") ?: "mp4"
            list += Movie(
                id = id,
                name = o.str("name") ?: "Film $id",
                poster = o.str("stream_icon"),
                categoryId = o.str("category_id") ?: "",
                rating = o.str("rating"),
                url = "$base/movie/$user/$pass/$id.$ext",
                added = o.str("added")?.toLongOrNull() ?: 0,
            )
        }
        return list
    }

    suspend fun vodInfo(movie: Movie): MovieInfo {
        val text = fetch(apiUrl("&action=get_vod_info&vod_id=${movie.id}")).trim()
        if (!text.startsWith("{")) return MovieInfo(null, null, null, null, null, null, null)
        val info = JSONObject(text).optJSONObject("info") ?: JSONObject()
        return MovieInfo(
            plot = info.str("plot") ?: info.str("description"),
            genre = info.str("genre"),
            cast = info.str("cast") ?: info.str("actors"),
            director = info.str("director"),
            year = (info.str("releasedate") ?: info.str("release_date"))?.take(4),
            duration = info.str("duration"),
            backdrop = firstImage(info.opt("backdrop_path")) ?: info.str("cover_big"),
            rating = info.str("rating")?.takeIf { it != "0" && it != "0.0" },
            trailer = info.str("youtube_trailer"),
        )
    }

    // ---------- Diziler ----------
    suspend fun series(): List<Series> {
        val arr = fetchArray("&action=get_series")
        val list = ArrayList<Series>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.str("series_id") ?: continue
            list += Series(
                id = id,
                name = o.str("name") ?: "Dizi $id",
                cover = o.str("cover"),
                categoryId = o.str("category_id") ?: "",
                plot = o.str("plot"),
                rating = o.str("rating"),
                backdrop = firstImage(o.opt("backdrop_path")),
                genre = o.str("genre"),
                year = (o.str("releaseDate") ?: o.str("release_date") ?: o.str("year"))?.take(4),
                added = o.str("last_modified")?.toLongOrNull() ?: 0,
            )
        }
        return list
    }

    suspend fun seriesInfo(series: Series): SeriesInfo {
        val text = fetch(apiUrl("&action=get_series_info&series_id=${series.id}")).trim()
        if (!text.startsWith("{")) return SeriesInfo(series.plot, null, null, null, emptyMap())
        val root = JSONObject(text)
        val info = root.optJSONObject("info") ?: JSONObject()
        val seasons = sortedMapOf<Int, MutableList<Episode>>()

        fun addEpisode(o: JSONObject, seasonHint: Int?) {
            val id = o.str("id") ?: return
            val season = o.str("season")?.toIntOrNull() ?: seasonHint ?: 1
            val num = o.str("episode_num")?.toIntOrNull() ?: 0
            val ext = o.str("container_extension") ?: "mp4"
            val epInfo = o.optJSONObject("info")
            seasons.getOrPut(season) { mutableListOf() } += Episode(
                id = id,
                title = o.str("title") ?: "Bölüm $num",
                season = season,
                episode = num,
                plot = epInfo?.str("plot"),
                image = epInfo?.str("movie_image"),
                url = "$base/series/$user/$pass/$id.$ext",
                duration = epInfo?.str("duration"),
            )
        }

        when (val eps = root.opt("episodes")) {
            is JSONObject -> {
                val keys = eps.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = eps.optJSONArray(k) ?: continue
                    for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { addEpisode(it, k.toIntOrNull()) }
                }
            }
            is JSONArray -> {
                for (i in 0 until eps.length()) {
                    when (val item = eps.opt(i)) {
                        is JSONArray -> for (j in 0 until item.length()) item.optJSONObject(j)?.let { addEpisode(it, i + 1) }
                        is JSONObject -> addEpisode(item, null)
                    }
                }
            }
        }

        return SeriesInfo(
            plot = info.str("plot") ?: series.plot,
            genre = info.str("genre"),
            cast = info.str("cast"),
            backdrop = firstImage(info.opt("backdrop_path")) ?: series.backdrop,
            seasons = seasons.mapValues { (_, list) -> list.sortedBy { it.episode } },
            rating = (info.str("rating") ?: series.rating)?.takeIf { it != "0" && it != "0.0" },
            year = (info.str("releaseDate") ?: info.str("release_date"))?.take(4) ?: series.year,
            trailer = info.str("youtube_trailer"),
        )
    }

    // ---------- EPG ----------
    suspend fun shortEpg(streamId: String, limit: Int = 6): List<EpgItem> {
        val text = fetch(apiUrl("&action=get_short_epg&stream_id=$streamId&limit=$limit")).trim()
        if (!text.startsWith("{")) return emptyList()
        val arr = JSONObject(text).optJSONArray("epg_listings") ?: return emptyList()
        val now = System.currentTimeMillis()
        val list = mutableListOf<EpgItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val start = (o.str("start_timestamp")?.toLongOrNull() ?: continue) * 1000
            val end = (o.str("stop_timestamp")?.toLongOrNull() ?: continue) * 1000
            if (end < now) continue
            list += EpgItem(b64(o.str("title")), b64(o.str("description")), start, end)
        }
        return list.sortedBy { it.start }
    }

    /** Kanalın birkaç günlük tam yayın akışı (geçmiş programlar dahil). */
    suspend fun fullEpg(streamId: String): List<EpgItem> {
        val text = fetch(apiUrl("&action=get_simple_data_table&stream_id=$streamId")).trim()
        if (!text.startsWith("{")) return emptyList()
        val arr = JSONObject(text).optJSONArray("epg_listings") ?: return emptyList()
        val byStart = sortedMapOf<Long, EpgItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val start = (o.str("start_timestamp")?.toLongOrNull() ?: continue) * 1000
            val end = (o.str("stop_timestamp")?.toLongOrNull() ?: continue) * 1000
            if (end <= start) continue
            byStart[start] = EpgItem(b64(o.str("title")), b64(o.str("description")), start, end)
        }
        // Üst üste binen kayıtları kırp
        val list = byStart.values.toMutableList()
        for (i in 0 until list.size - 1) {
            if (list[i].end > list[i + 1].start) list[i] = list[i].copy(end = list[i + 1].start)
        }
        return list.filter { it.end > it.start }
    }

    /** Arşivdeki bir programın oynatma adresi (Xtream timeshift). */
    fun catchupUrl(streamId: String, startMs: Long, endMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US).apply { timeZone = serverTimeZone }
        val minutes = ((endMs - startMs + 59_999) / 60_000).coerceAtLeast(1)
        return "$base/timeshift/$user/$pass/$minutes/${fmt.format(Date(startMs))}/$streamId.ts"
    }

    companion object {
        private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

        private fun b64(s: String?): String {
            if (s.isNullOrEmpty()) return ""
            return runCatching { String(Base64.decode(s, Base64.DEFAULT), Charsets.UTF_8) }.getOrDefault(s)
        }

        private fun firstImage(v: Any?): String? = when (v) {
            is JSONArray -> if (v.length() > 0) v.optString(0).takeIf { it.isNotBlank() && it != "null" } else null
            is String -> v.takeIf { it.isNotBlank() && it != "null" }
            else -> null
        }
    }
}

/** JSON alanını güvenli şekilde metin olarak oku (null, "null" ve boş değerler -> null). */
fun JSONObject.str(key: String): String? {
    val v = opt(key)
    if (v == null || v == JSONObject.NULL) return null
    val s = v.toString().trim()
    return if (s.isEmpty() || s == "null") null else s
}

/** Kullanıcının girdiği sunucu adresini düzelt. */
fun normalizeServer(input: String): String {
    var s = input.trim().trimEnd('/')
    if (s.endsWith("/player_api.php")) s = s.removeSuffix("/player_api.php")
    if (s.endsWith("/get.php")) s = s.removeSuffix("/get.php")
    if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) s = "http://$s"
    return s
}
