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
        get() = prefs.getString(scoped("lastSubtitleLang"), null)
        set(value) {
            prefs.edit().putString(scoped("lastSubtitleLang"), value).apply()
        }

    /** Canlı TV ekranında seçili kanalın sessiz önizlemesi */
    var livePreview: Boolean
        get() = prefs.getBoolean("livePreview", true)
        set(value) {
            prefs.edit().putBoolean("livePreview", value).apply()
        }

    /** Çoklu izleme (2'li / 4'lü ekran) düğmeleri görünsün mü. Varsayılan kapalı. */
    var multiView: Boolean
        get() = prefs.getBoolean("multiView", false)
        set(value) {
            prefs.edit().putBoolean("multiView", value).apply()
        }

    /** Hatırlatılan program başlayınca kanala otomatik geçilsin mi */
    var reminderAutoSwitch: Boolean
        get() = prefs.getBoolean("reminderAutoSwitch", true)
        set(value) {
            prefs.edit().putBoolean("reminderAutoSwitch", value).apply()
        }

    /** Uygulama açılınca son izlenen canlı kanal doğrudan başlasın mı */
    var autoStartLive: Boolean
        get() = prefs.getBoolean("autoStartLive", false)
        set(value) {
            prefs.edit().putBoolean("autoStartLive", value).apply()
        }

    /** Oynatıcı ön yükleme miktarı: "normal", "high", "max" */
    var bufferMode: String
        get() = prefs.getString("bufferMode", "normal") ?: "normal"
        set(value) {
            prefs.edit().putString("bufferMode", value).apply()
        }

    // ---------- Hatırlatmalar ----------
    private fun loadReminders(): List<Reminder> {
        val arr = runCatching { JSONArray(prefs.getString(scoped("reminders"), "[]") ?: "[]") }.getOrDefault(JSONArray())
        val now = System.currentTimeMillis()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Reminder(
                o.optString("acc"), o.optString("ch"), o.optString("chName"), o.optString("title"),
                o.optLong("start"), o.optLong("end"),
            ).takeIf { it.end > now }
        }.sortedBy { it.start }
    }

    private fun writeReminders(list: List<Reminder>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject().put("acc", it.accountId).put("ch", it.channelId).put("chName", it.channelName)
                    .put("title", it.title).put("start", it.start).put("end", it.end)
            )
        }
        prefs.edit().putString(scoped("reminders"), arr.toString()).apply()
    }

    private val rem = MutableStateFlow(loadReminders())
    val reminders: StateFlow<List<Reminder>> = rem

    fun addReminder(r: Reminder) {
        val list = (rem.value.filter { it.key != r.key } + r).sortedBy { it.start }
        rem.value = list
        writeReminders(list)
    }

    fun removeReminder(key: String) {
        val list = rem.value.filter { it.key != key }
        rem.value = list
        writeReminders(list)
    }

    // ---------- Favori sırası ----------
    private fun loadFavOrder(): List<String> {
        val arr = runCatching { JSONArray(prefs.getString(scoped("favOrder"), "[]") ?: "[]") }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { arr.optString(it) }
    }

    private val favOrd = MutableStateFlow(loadFavOrder())
    /** Favori anahtarlarının kullanıcının dizdiği sırası */
    val favoriteOrder: StateFlow<List<String>> = favOrd

    fun setFavoriteOrder(keys: List<String>) {
        favOrd.value = keys
        val arr = JSONArray()
        keys.forEach { arr.put(it) }
        prefs.edit().putString(scoped("favOrder"), arr.toString()).apply()
    }

    // ---------- Dizi başına ses/altyazı seçimi ----------
    /** Kayıtlı seçim: ilk değer ses dili, ikinci altyazı dili ("off" = kapalı). Kayıt yoksa null. */
    fun seriesTracks(seriesId: String): Pair<String?, String?>? {
        val raw = prefs.getString(scoped("tracks:$seriesId"), null) ?: return null
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        return o.optString("a").ifBlank { null } to o.optString("s").ifBlank { null }
    }

    fun setSeriesTracks(seriesId: String, audio: String?, subtitle: String?) {
        val o = JSONObject().put("a", audio ?: "").put("s", subtitle ?: "")
        prefs.edit().putString(scoped("tracks:$seriesId"), o.toString()).apply()
    }

    fun clearSeriesTracks(seriesId: String) {
        prefs.edit().remove(scoped("tracks:$seriesId")).apply()
    }

    // ---------- Son izlenen kanallar ----------
    private fun loadRecentLive(): List<String> {
        val arr = runCatching { JSONArray(prefs.getString(scoped("recentLive"), "[]") ?: "[]") }.getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
    }

    private val recent = MutableStateFlow(loadRecentLive())
    /** "hesapId|kanalId" biçiminde, en yeni başta */
    val recentLive: StateFlow<List<String>> = recent

    fun addRecentLive(accountId: String, channelId: String) {
        val key = "$accountId|$channelId"
        val list = (listOf(key) + recent.value.filter { it != key }).take(20)
        recent.value = list
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        prefs.edit().putString(scoped("recentLive"), arr.toString()).apply()
    }

    // ---------- Favoriler ----------
    // ---------- Profiller ----------
    fun profiles(): List<Profile> {
        val arr = runCatching { JSONArray(prefs.getString("profiles", "[]") ?: "[]") }.getOrDefault(JSONArray())
        val list = mutableListOf<Profile>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list += Profile(o.optString("id"), o.optString("name"), o.optInt("color"), o.optString("icon"))
        }
        if (list.none { it.id == DEFAULT_PROFILE }) list.add(0, Profile(DEFAULT_PROFILE, "Ana profil", 0))
        return list
    }

    private fun writeProfiles(list: List<Profile>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("color", it.color).put("icon", it.icon)) }
        prefs.edit().putString("profiles", arr.toString()).apply()
    }

    var activeProfileId: String
        get() = prefs.getString("activeProfile", DEFAULT_PROFILE) ?: DEFAULT_PROFILE
        private set(value) {
            prefs.edit().putString("activeProfile", value).commit()
        }

    val activeProfile: Profile
        get() = profiles().firstOrNull { it.id == activeProfileId } ?: profiles().first()

    /** Ana profil eski anahtarları kullanır (mevcut kayıtlar korunur), diğerleri kendi önekini alır. */
    private fun scoped(base: String, profileId: String = activeProfileId): String =
        if (profileId == DEFAULT_PROFILE) base else "$base@$profileId"

    fun switchProfile(id: String) {
        activeProfileId = if (profiles().any { it.id == id }) id else DEFAULT_PROFILE
        favs.value = loadFavorites()
        hist.value = loadHistory()
        recent.value = loadRecentLive()
        rem.value = loadReminders()
        favOrd.value = loadFavOrder()
    }

    fun addProfile(name: String, color: Int? = null, icon: String = ""): Profile {
        val list = profiles()
        val used = list.map { it.color }.toSet()
        val c = color ?: (0 until 8).firstOrNull { it !in used } ?: (list.size % 8)
        val p = Profile(java.util.UUID.randomUUID().toString().take(8), name, c, icon)
        writeProfiles(list + p)
        return p
    }

    fun renameProfile(id: String, name: String) {
        writeProfiles(profiles().map { if (it.id == id) it.copy(name = name) else it })
    }

    fun updateProfile(id: String, name: String, color: Int, icon: String) {
        writeProfiles(profiles().map { if (it.id == id) it.copy(name = name, color = color, icon = icon) else it })
    }

    /** Profili ve ona ait favori, geçmiş ve kaldığın yer kayıtlarını siler. Ana profil silinemez. */
    fun deleteProfile(id: String) {
        if (id == DEFAULT_PROFILE) return
        writeProfiles(profiles().filter { it.id != id })
        val e = prefs.edit()
        prefs.all.keys
            .filter { it.endsWith("@$id") || it.startsWith("pos@$id:") }
            .forEach { e.remove(it) }
        e.apply()
        if (activeProfileId == id) switchProfile(DEFAULT_PROFILE)
    }

    private fun loadFavorites(): Set<String> =
        prefs.getStringSet(scoped("favorites"), emptySet())?.toSet() ?: emptySet()

    private val favs = MutableStateFlow(loadFavorites())
    val favorites: StateFlow<Set<String>> = favs

    fun toggleFavorite(key: String) {
        val set = favs.value.toMutableSet()
        if (!set.add(key)) set.remove(key)
        favs.value = set
        prefs.edit().putStringSet(scoped("favorites"), HashSet(set)).apply()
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
        val arr = runCatching { JSONArray(prefs.getString(scoped("history"), "[]") ?: "[]") }.getOrDefault(JSONArray())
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
                wideImage = o.optString("wide").takeIf { it.isNotBlank() },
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
                    .put("wide", e.wideImage ?: "")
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
        prefs.edit().putString(scoped("history"), arr.toString()).apply()
    }

    // ---------- Kaldığın yer ----------
    private fun posKey(key: String): String {
        val pid = activeProfileId
        return if (pid == DEFAULT_PROFILE) "pos:$key" else "pos@$pid:$key"
    }

    fun position(key: String): Long = prefs.getLong(posKey(key), 0L)

    fun savePosition(key: String, positionMs: Long) {
        prefs.edit().putLong(posKey(key), positionMs).apply()
    }
}
