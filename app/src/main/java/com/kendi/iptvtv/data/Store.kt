package com.kendi.iptvtv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Hesaplar, favoriler, kaldığın yer ve ayarlar için basit yerel depolama. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("iptv_store", Context.MODE_PRIVATE)

    // ---------- Hesaplar ----------
    fun accounts(): List<Account> {
        val arr = runCatching { JSONArray(prefs.getString("accounts", "[]") ?: "[]") }.getOrDefault(JSONArray())
        val result = mutableListOf<Account>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            result += Account(
                id = o.optString("id"),
                name = o.optString("name"),
                type = runCatching { AccountType.valueOf(o.optString("type")) }.getOrDefault(AccountType.XTREAM),
                server = o.optString("server"),
                username = o.optString("username"),
                password = o.optString("password"),
                m3uUrl = o.optString("m3uUrl"),
            )
        }
        return result
    }

    fun saveAccount(account: Account) {
        val list = accounts()
        val updated = if (list.any { it.id == account.id }) {
            list.map { if (it.id == account.id) account else it }
        } else {
            list + account
        }
        writeAccounts(updated)
    }

    fun deleteAccount(id: String) {
        writeAccounts(accounts().filter { it.id != id })
        if (lastAccountId == id) lastAccountId = null
    }

    private fun writeAccounts(list: List<Account>) {
        val arr = JSONArray()
        list.forEach { a ->
            arr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("name", a.name)
                    .put("type", a.type.name)
                    .put("server", a.server)
                    .put("username", a.username)
                    .put("password", a.password)
                    .put("m3uUrl", a.m3uUrl)
            )
        }
        prefs.edit().putString("accounts", arr.toString()).apply()
    }

    var lastAccountId: String?
        get() = prefs.getString("lastAccount", null)
        set(value) {
            prefs.edit().putString("lastAccount", value).apply()
        }

    // ---------- Ayarlar ----------
    /** Xtream canlı yayın formatı: "ts" veya "m3u8" */
    var liveFormat: String
        get() = prefs.getString("liveFormat", "ts") ?: "ts"
        set(value) {
            prefs.edit().putString("liveFormat", value).apply()
        }

    /** Altyazı tercihi: "tr_en" (Türkçe, yoksa İngilizce), "tr" (sadece Türkçe), "off" (kapalı) */
    var subtitleMode: String
        get() = prefs.getString("subtitleMode", "tr_en") ?: "tr_en"
        set(value) {
            prefs.edit().putString("subtitleMode", value).apply()
        }

    /** Altyazı boyutu: "s" (küçük), "m" (orta), "l" (büyük), "xl" (çok büyük) */
    var subtitleSize: String
        get() = prefs.getString("subtitleSize", "m") ?: "m"
        set(value) {
            prefs.edit().putString("subtitleSize", value).apply()
        }

    /** Dizilerde "İntroyu geç" ile kaç saniye ileri atlanacağı */
    var introSkipSec: Int
        get() = prefs.getInt("introSkipSec", 90)
        set(value) {
            prefs.edit().putInt("introSkipSec", value).apply()
        }

    /** Bölüm sonunda geri sayımla sonraki bölüme otomatik geç */
    var autoNext: Boolean
        get() = prefs.getBoolean("autoNext", true)
        set(value) {
            prefs.edit().putBoolean("autoNext", value).apply()
        }

    /** Bölüm başında "İntroyu geç" kutusu gösterilsin mi (kapalıyken ▼ menüsünde yine var) */
    var introHint: Boolean
        get() = prefs.getBoolean("introHint", true)
        set(value) {
            prefs.edit().putBoolean("introHint", value).apply()
        }

    /**
     * Sonraki bölüm davranışı: "auto" (geri sayımla otomatik geç), "button" (sadece düğme), "off" (hiç gösterme).
     * Eski "autoNext" ayarından geçiş: açıksa auto, kapalıysa button.
     */
    var nextMode: String
        get() = prefs.getString("nextMode", null) ?: if (autoNext) "auto" else "button"
        set(value) {
            prefs.edit().putString("nextMode", value).apply()
        }

    /** Bölüm bitimine kaç saniye kala "Sonraki bölüm" gösterilsin */
    var nextEpisodeSec: Int
        get() = prefs.getInt("nextEpisodeSec", 60)
        set(value) {
            prefs.edit().putInt("nextEpisodeSec", value).apply()
        }

    /** Ses uyumluluk modu: Dolby/DTS sesi TV'ye doğrudan aktarmak yerine uygulama içinde çözer */
    var audioCompat: Boolean
        get() = prefs.getBoolean("audioCompat", false)
        set(value) {
            prefs.edit().putBoolean("audioCompat", value).apply()
        }

    /** Ses dili tercihi: "orig" (dosyanın varsayılanı) veya "tr" (Türkçe öncelikli) */
    var audioMode: String
        get() = prefs.getString("audioMode", "orig") ?: "orig"
        set(value) {
            prefs.edit().putString("audioMode", value).apply()
        }

    /** Oynatıcıda elle seçilen son altyazı dili; sonraki bölümlerde önce bu denenir. */
    var lastSubtitleLang: String?
        get() = prefs.getString("lastSubtitleLang", null)
        set(value) {
            prefs.edit().putString("lastSubtitleLang", value).apply()
        }

    // ---------- Favoriler ----------
    private val favs = MutableStateFlow(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet())
    val favorites: StateFlow<Set<String>> = favs

    fun toggleFavorite(key: String) {
        val set = favs.value.toMutableSet()
        if (!set.add(key)) set.remove(key)
        favs.value = set
        prefs.edit().putStringSet("favorites", HashSet(set)).apply()
    }

    // ---------- İzlemeye devam et ----------
    private val hist = MutableStateFlow(loadHistory())
    val history: StateFlow<List<HistoryEntry>> = hist

    fun upsertHistory(entry: HistoryEntry) {
        val list = (listOf(entry) + hist.value.filter { it.key != entry.key }).take(40)
        hist.value = list
        writeHistory(list)
    }

    fun removeHistory(key: String) {
        val list = hist.value.filter { it.key != key }
        hist.value = list
        writeHistory(list)
    }

    private fun loadHistory(): List<HistoryEntry> {
        val arr = runCatching { JSONArray(prefs.getString("history", "[]") ?: "[]") }.getOrDefault(JSONArray())
        val out = mutableListOf<HistoryEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += HistoryEntry(
                key = o.optString("key"),
                accountId = o.optString("accountId"),
                kind = o.optString("kind"),
                id = o.optString("id"),
                title = o.optString("title"),
                image = o.optString("image").takeIf { it.isNotBlank() },
                episodeId = o.optString("episodeId").takeIf { it.isNotBlank() },
                season = o.optInt("season"),
                episode = o.optInt("episode"),
                episodeTitle = o.optString("episodeTitle").takeIf { it.isNotBlank() },
                url = o.optString("url"),
                resumeKey = o.optString("resumeKey"),
                positionMs = o.optLong("positionMs"),
                durationMs = o.optLong("durationMs"),
                updatedAt = o.optLong("updatedAt"),
            )
        }
        return out
    }

    private fun writeHistory(list: List<HistoryEntry>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject()
                    .put("key", e.key)
                    .put("accountId", e.accountId)
                    .put("kind", e.kind)
                    .put("id", e.id)
                    .put("title", e.title)
                    .put("image", e.image ?: "")
                    .put("episodeId", e.episodeId ?: "")
                    .put("season", e.season)
                    .put("episode", e.episode)
                    .put("episodeTitle", e.episodeTitle ?: "")
                    .put("url", e.url)
                    .put("resumeKey", e.resumeKey)
                    .put("positionMs", e.positionMs)
                    .put("durationMs", e.durationMs)
                    .put("updatedAt", e.updatedAt)
            )
        }
        prefs.edit().putString("history", arr.toString()).apply()
    }

    // ---------- Kaldığın yer ----------
    fun position(key: String): Long = prefs.getLong("pos:$key", 0L)

    fun savePosition(key: String, positionMs: Long) {
        prefs.edit().putLong("pos:$key", positionMs).apply()
    }
}
