package com.kendi.iptvtv.data

enum class AccountType { XTREAM, M3U }

data class Account(
    val id: String,
    val name: String,
    val type: AccountType,
    val server: String = "",
    val username: String = "",
    val password: String = "",
    val m3uUrl: String = "",
)

data class UserInfo(
    val status: String?,
    val expDate: Long?,          // milisaniye, null = süresiz / bilinmiyor
    val maxConnections: String?,
    val activeConnections: String?,
)

data class Category(val id: String, val name: String)

data class LiveChannel(
    val id: String,
    val num: Int,
    val name: String,
    val logo: String?,
    val categoryId: String,
    val epgId: String?,
    val url: String,
    /** Sağlayıcı bu kanalın geçmiş yayınlarını arşivde tutuyor mu (Xtream tv_archive) */
    val archive: Boolean = false,
    /** Arşivin kaç gün geriye gittiği */
    val archiveDays: Int = 0,
)

data class Movie(
    val id: String,
    val name: String,
    val poster: String?,
    val categoryId: String,
    val rating: String?,
    val url: String,
    /** Sunucuya eklenme zamanı (sn), "yeni eklenenler" sıralaması için */
    val added: Long = 0,
)

data class Series(
    val id: String,
    val name: String,
    val cover: String?,
    val categoryId: String,
    val plot: String?,
    val rating: String?,
    val backdrop: String? = null,
    val genre: String? = null,
    val year: String? = null,
    val added: Long = 0,
)

data class Episode(
    val id: String,
    val title: String,
    val season: Int,
    val episode: Int,
    val plot: String?,
    val image: String?,
    val url: String,
    /** "00:24:13" gibi; yoksa null */
    val duration: String? = null,
)

data class SeriesInfo(
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val backdrop: String?,
    val seasons: Map<Int, List<Episode>>,
    val rating: String? = null,
    val year: String? = null,
    val trailer: String? = null,
)

data class MovieInfo(
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val director: String?,
    val year: String?,
    val duration: String?,
    val backdrop: String?,
    val rating: String? = null,
    val trailer: String? = null,
)

data class EpgItem(
    val title: String,
    val description: String,
    val start: Long, // milisaniye
    val end: Long,
)

/** Kategori listelerinde kullanılan sanal kategoriler */
const val CAT_ALL = "__all__"
const val CAT_FAV = "__fav__"
const val CAT_RECENT = "__recent__"
const val CAT_NEW = "__new__"

fun favKey(type: String, accountId: String, id: String) = "$type:$accountId:$id"

/** "İzlemeye devam et" kaydı: film başına bir, dizi başına bir (son izlenen bölüm). */
data class HistoryEntry(
    val key: String,            // "movie:<hesap>:<id>" veya "series:<hesap>:<diziId>"
    val accountId: String,
    val kind: String,           // "movie" veya "series"
    val id: String,             // film id veya dizi id
    val title: String,          // film adı veya dizi adı
    val image: String?,
    /** Geniş (16:9) görsel: bölüm resmi ya da arka plan; "izlemeye devam et" kartı için */
    val wideImage: String? = null,
    val episodeId: String?,
    val season: Int,
    val episode: Int,
    val episodeTitle: String?,
    val url: String,
    val resumeKey: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
)

/** Aile içi izleme profili. "default" kimlikli ana profil silinemez. */
data class Profile(val id: String, val name: String, val color: Int, val icon: String = "")

const val DEFAULT_PROFILE = "default"

/** Yayın akışından kurulan program hatırlatması. */
data class Reminder(
    val accountId: String,
    val channelId: String,
    val channelName: String,
    val title: String,
    val start: Long,
    val end: Long,
) {
    val key: String get() = "$accountId|$channelId|$start"
}
