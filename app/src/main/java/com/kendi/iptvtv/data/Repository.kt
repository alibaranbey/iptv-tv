package com.kendi.iptvtv.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Seçili hesabın içeriğini yükler ve bellekte önbellekler. */
class Repository(private val store: Store) {

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    var account: Account? = null
        private set
    var userInfo: UserInfo? = null
        private set

    private var api: XtreamApi? = null
    private val mutex = Mutex()

    private var liveCats: List<Category>? = null
    private var live: List<LiveChannel>? = null
    private var vodCats: List<Category>? = null
    private var movies: List<Movie>? = null
    private var seriesCats: List<Category>? = null
    private var seriesList: List<Series>? = null
    private var m3uEpisodes: Map<String, List<Episode>> = emptyMap()

    suspend fun login(acc: Account) {
        mutex.withLock {
            account = null
            api = null
            userInfo = null
            clearCacheLocked()
            if (acc.type == AccountType.XTREAM) {
                val a = XtreamApi(http, acc, store.liveFormat)
                userInfo = a.authenticate()
                api = a
            } else {
                loadM3uLocked(acc)
            }
            account = acc
        }
        store.lastAccountId = acc.id
    }

    /** Listeleri sunucudan yeniden çekmek için önbelleği temizler. */
    suspend fun clearCache() {
        mutex.withLock {
            clearCacheLocked()
            val acc = account
            if (acc != null && acc.type == AccountType.XTREAM) api = XtreamApi(http, acc, store.liveFormat)
        }
    }

    private class Timed(val at: Long, val items: List<EpgItem>)
    private val shortEpgCache = ConcurrentHashMap<String, Timed>()
    private val fullEpgCache = ConcurrentHashMap<String, Timed>()

    private fun clearCacheLocked() {
        shortEpgCache.clear(); fullEpgCache.clear(); movieInfoCache.clear()
        liveCats = null; live = null
        vodCats = null; movies = null
        seriesCats = null; seriesList = null
        m3uEpisodes = emptyMap()
    }

    private suspend fun <T : Any> cached(
        get: () -> T?,
        set: (T) -> Unit,
        fromApi: suspend (XtreamApi) -> T,
    ): T = mutex.withLock {
        get()?.let { return@withLock it }
        val acc = account ?: throw IOException("Önce bir hesaba giriş yapın.")
        if (acc.type == AccountType.M3U) {
            loadM3uLocked(acc)
            get() ?: throw IOException("Liste boş.")
        } else {
            val value = fromApi(api ?: throw IOException("Oturum bulunamadı."))
            set(value)
            value
        }
    }

    suspend fun liveCategories(): List<Category> = cached({ liveCats }, { liveCats = it }) { it.liveCategories() }
    suspend fun liveChannels(): List<LiveChannel> = cached({ live }, { live = it }) { it.liveStreams() }
    suspend fun movieCategories(): List<Category> = cached({ vodCats }, { vodCats = it }) { it.vodCategories() }
    suspend fun movies(): List<Movie> = cached({ movies }, { movies = it }) { it.vodStreams() }
    suspend fun seriesCategories(): List<Category> = cached({ seriesCats }, { seriesCats = it }) { it.seriesCategories() }
    suspend fun series(): List<Series> = cached({ seriesList }, { seriesList = it }) { it.series() }

    /** Önbellekte hazır veri varsa beklemeden döndürür (ekrana geri dönüşte yükleme ekranı görünmesin diye). */
    fun peekMovies(): Pair<List<Category>, List<Movie>>? {
        val c = vodCats ?: return null
        val m = movies ?: return null
        return c to m
    }

    fun peekSeries(): Pair<List<Category>, List<Series>>? {
        val c = seriesCats ?: return null
        val s = seriesList ?: return null
        return c to s
    }

    private val movieInfoCache = ConcurrentHashMap<String, MovieInfo>()

    /** Film ayrıntısı (önbellekli: gezinirken üstteki büyük alan her seferinde yeniden istemesin). */
    suspend fun movieInfo(movie: Movie): MovieInfo? {
        movieInfoCache[movie.id]?.let { return it }
        val info = api?.takeIf { account?.type == AccountType.XTREAM }?.vodInfo(movie) ?: return null
        movieInfoCache[movie.id] = info
        return info
    }

    fun peekMovieInfo(id: String): MovieInfo? = movieInfoCache[id]

    suspend fun seriesInfo(series: Series): SeriesInfo {
        val acc = account ?: throw IOException("Önce bir hesaba giriş yapın.")
        return if (acc.type == AccountType.M3U) {
            val eps = m3uEpisodes[series.id].orEmpty()
            SeriesInfo(null, null, null, null, eps.groupBy { it.season }.toSortedMap())
        } else {
            (api ?: throw IOException("Oturum bulunamadı.")).seriesInfo(series)
        }
    }

    /** Şimdiki ve sonraki birkaç program (5 dk önbellekli). */
    suspend fun shortEpg(channel: LiveChannel): List<EpgItem> {
        val a = api ?: return emptyList()
        if (account?.type != AccountType.XTREAM) return emptyList()
        val now = System.currentTimeMillis()
        shortEpgCache[channel.id]?.let { c ->
            if (now - c.at < 5 * 60_000 && c.items.none { it.end < now }) return c.items
        }
        val list = a.shortEpg(channel.id)
        shortEpgCache[channel.id] = Timed(now, list)
        return list
    }

    /** Önbellekte varsa beklemeden döndürür. */
    fun peekShortEpg(channelId: String): List<EpgItem>? {
        val now = System.currentTimeMillis()
        return shortEpgCache[channelId]?.items?.filter { it.end > now }
    }

    /** Geçmiş günler dahil tam yayın akışı (15 dk önbellekli). */
    suspend fun fullEpg(channel: LiveChannel): List<EpgItem> {
        val a = api ?: return emptyList()
        if (account?.type != AccountType.XTREAM) return emptyList()
        val now = System.currentTimeMillis()
        fullEpgCache[channel.id]?.let { if (now - it.at < 15 * 60_000) return it.items }
        val list = a.fullEpg(channel.id)
        fullEpgCache[channel.id] = Timed(now, list)
        return list
    }

    fun cachedChannel(id: String): LiveChannel? = live?.firstOrNull { it.id == id }

    /** Paketin aynı anda izin verdiği yayın sayısı (çoklu izleme için, en fazla 4; bilinmiyorsa 4). */
    val maxStreams: Int
        get() = userInfo?.maxConnections?.toIntOrNull()?.takeIf { it > 0 }?.coerceAtMost(4) ?: 4

    /** Çoklu izleme ayarı açık ve paket en az 2 bağlantıya izin veriyor mu? */
    val multiViewAvailable: Boolean
        get() = store.multiView && maxStreams >= 2

    /** Bu program arşivden izlenebilir mi? */
    fun canCatchup(channel: LiveChannel, item: EpgItem, now: Long = System.currentTimeMillis()): Boolean {
        if (account?.type != AccountType.XTREAM || !channel.archive) return false
        val days = if (channel.archiveDays > 0) channel.archiveDays else 3
        return item.start < now && item.start >= now - days * 86_400_000L
    }

    fun catchupUrl(channel: LiveChannel, item: EpgItem): String? {
        if (!canCatchup(channel, item)) return null
        val end = minOf(item.end, System.currentTimeMillis())
        return api?.catchupUrl(channel.id, item.start, end)
    }

    // ---------- M3U ----------
    private class SeriesBuild(val id: String, val name: String, val cover: String?, val group: String) {
        val episodes = mutableListOf<Episode>()
    }

    private val episodeRegex = Regex("""^(.*?)[\s._\-|]*S(\d{1,2})\s*[._\-]?\s*E(\d{1,4})""", RegexOption.IGNORE_CASE)
    private val videoExt = listOf(".mp4", ".mkv", ".avi", ".mov", ".m4v")

    private suspend fun loadM3uLocked(acc: Account) {
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(acc.m3uUrl).header("User-Agent", USER_AGENT).build()
            val entries = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Liste indirilemedi: HTTP ${resp.code}")
                val body = resp.body ?: throw IOException("Sunucu boş yanıt döndü.")
                body.charStream().buffered().use { M3uParser.parse(it) }
            }
            if (entries.isEmpty()) throw IOException("Listede içerik bulunamadı. M3U adresini kontrol edin.")

            val liveOut = ArrayList<LiveChannel>()
            val movieOut = ArrayList<Movie>()
            val liveGroups = LinkedHashSet<String>()
            val movieGroups = LinkedHashSet<String>()
            val seriesGroups = LinkedHashSet<String>()
            val seriesMap = LinkedHashMap<String, SeriesBuild>()

            entries.forEachIndexed { i, e ->
                val u = e.url.lowercase().substringBefore('?')
                when {
                    "/series/" in u -> {
                        val m = episodeRegex.find(e.name)
                        val show = m?.groupValues?.get(1)?.trim()?.trimEnd('-', '.', '|', ':')?.trim()
                            ?.takeIf { it.isNotBlank() } ?: e.name
                        val key = "${e.group}|$show"
                        val b = seriesMap.getOrPut(key) { SeriesBuild("m3u-s-${seriesMap.size}", show, e.logo, e.group) }
                        val season = m?.groupValues?.get(2)?.toIntOrNull() ?: 1
                        val ep = m?.groupValues?.get(3)?.toIntOrNull() ?: (b.episodes.size + 1)
                        b.episodes += Episode("m3u-e-$i", e.name, season, ep, null, e.logo, e.url)
                        seriesGroups += e.group
                    }
                    "/movie/" in u || videoExt.any { u.endsWith(it) } -> {
                        movieOut += Movie("m3u-m-$i", e.name, e.logo, e.group, null, e.url)
                        movieGroups += e.group
                    }
                    else -> {
                        liveOut += LiveChannel("m3u-l-$i", liveOut.size + 1, e.name, e.logo, e.group, e.tvgId, e.url)
                        liveGroups += e.group
                    }
                }
            }

            liveCats = liveGroups.map { Category(it, it) }
            live = liveOut
            vodCats = movieGroups.map { Category(it, it) }
            movies = movieOut
            seriesCats = seriesGroups.map { Category(it, it) }
            seriesList = seriesMap.values.map { Series(it.id, it.name, it.cover, it.group, null, null) }
            m3uEpisodes = seriesMap.values.associate { b -> b.id to b.episodes.sortedWith(compareBy({ it.season }, { it.episode })) }
        }
    }
}

/**
 * "http://sunucu:8080/get.php?username=x&password=y&type=m3u_plus" gibi bir adres girildiyse
 * bunu Xtream hesabına çevirir (daha hızlı ve EPG/dizi detayları destekli).
 */
fun xtreamFromM3uUrl(url: String, id: String, name: String): Account? {
    val uri = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return null
    if (uri.path?.endsWith("get.php") != true) return null
    val user = uri.getQueryParameter("username") ?: return null
    val pass = uri.getQueryParameter("password") ?: return null
    val host = uri.host ?: return null
    val port = if (uri.port > 0) ":${uri.port}" else ""
    val server = "${uri.scheme ?: "http"}://$host$port"
    return Account(id, name.ifBlank { user }, AccountType.XTREAM, server, user, pass)
}
