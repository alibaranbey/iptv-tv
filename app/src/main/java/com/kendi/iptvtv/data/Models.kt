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
)

data class Movie(
    val id: String,
    val name: String,
    val poster: String?,
    val categoryId: String,
    val rating: String?,
    val url: String,
)

data class Series(
    val id: String,
    val name: String,
    val cover: String?,
    val categoryId: String,
    val plot: String?,
    val rating: String?,
)

data class Episode(
    val id: String,
    val title: String,
    val season: Int,
    val episode: Int,
    val plot: String?,
    val image: String?,
    val url: String,
)

data class SeriesInfo(
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val backdrop: String?,
    val seasons: Map<Int, List<Episode>>,
)

data class MovieInfo(
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val director: String?,
    val year: String?,
    val duration: String?,
    val backdrop: String?,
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

fun favKey(type: String, accountId: String, id: String) = "$type:$accountId:$id"
