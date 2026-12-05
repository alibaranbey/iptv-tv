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

    /** Bölüm bitimine kaç saniye kala "Sonraki bölüm" gösterilsin */
    var nextEpisodeSec: Int
        get() = prefs.getInt("nextEpisodeSec", 60)
        set(value) {
            prefs.edit().putInt("nextEpisodeSec", value).apply()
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

    // ---------- Kaldığın yer ----------
    fun position(key: String): Long = prefs.getLong("pos:$key", 0L)

    fun savePosition(key: String, positionMs: Long) {
        prefs.edit().putLong("pos:$key", positionMs).apply()
    }
}
