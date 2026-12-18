package com.kendi.iptvtv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.Episode
import com.kendi.iptvtv.data.Movie
import com.kendi.iptvtv.data.MovieInfo
import com.kendi.iptvtv.data.Series
import com.kendi.iptvtv.data.SeriesInfo
import com.kendi.iptvtv.data.favKey
import com.kendi.iptvtv.player.PlayItem
import com.kendi.iptvtv.player.WatchMeta
import com.kendi.iptvtv.player.play

/** Arka plan görseli + okunabilirlik için koyu geçiş. */
@Composable
private fun Backdrop(image: String?) {
    Box(Modifier.fillMaxSize()) {
        if (!image.isNullOrBlank()) {
            AsyncImage(
                model = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.45f),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.horizontalGradient(listOf(Bg, Bg.copy(alpha = 0.9f), Bg.copy(alpha = 0.55f))))
        )
    }
}

// =============================== FİLM DETAYI ===============================
@Composable
fun MovieDetailScreen(movie: Movie) {
    val context = LocalContext.current
    val store = Graph.store
    val accountId = Graph.repo.account?.id.orEmpty()
    val favs by store.favorites.collectAsState()
    val favK = favKey("movie", accountId, movie.id)
    val resumeKey = "movie:$accountId:${movie.id}"

    var position by remember { mutableLongStateOf(store.position(resumeKey)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { position = store.position(resumeKey) }

    val info by produceState<MovieInfo?>(null, movie.id) {
        value = runCatching { Graph.repo.movieInfo(movie) }.getOrNull()
    }
    val firstFocus = rememberInitialFocus()

    fun playMovie() {
        context.play(
            listOf(
                PlayItem(
                    movie.name, movie.url, isLive = false, resumeKey = resumeKey,
                    meta = WatchMeta("movie", movie.id, movie.name, movie.poster),
                )
            ),
            0,
        )
    }

    Box(Modifier.fillMaxSize()) {
        Backdrop(info?.backdrop ?: movie.poster)
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 64.dp, vertical = 48.dp)
        ) {
            Box(
                Modifier
                    .width(260.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(PanelLight)
            ) {
                AsyncImage(
                    model = movie.poster,
                    contentDescription = movie.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(40.dp))
            Column(Modifier.weight(1f)) {
                Text(movie.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, maxLines = 2)
                Spacer(Modifier.height(8.dp))
                val meta = listOfNotNull(
                    info?.year,
                    info?.duration,
                    movie.rating?.takeIf { it != "0" }?.let { "★ $it" },
                    info?.genre,
                ).joinToString("   ·   ")
                if (meta.isNotBlank()) Text(meta, color = Muted)
                Spacer(Modifier.height(24.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (position > 0) {
                        TvButton("Devam et (${formatPosition(position)})", modifier = Modifier.focusRequester(firstFocus)) {
                            playMovie()
                        }
                        TvButton("Baştan oynat") {
                            store.savePosition(resumeKey, 0)
                            position = 0
                            playMovie()
                        }
                    } else {
                        TvButton("Oynat", modifier = Modifier.focusRequester(firstFocus)) { playMovie() }
                    }
                    TvButton(if (favK in favs) "★ Favorilerden çıkar" else "☆ Favorilere ekle") {
                        store.toggleFavorite(favK)
                    }
                }

                Spacer(Modifier.height(24.dp))
                val i = info
                Text(
                    i?.plot ?: if (Graph.repo.account?.type == com.kendi.iptvtv.data.AccountType.XTREAM && i == null) "Bilgiler yükleniyor…" else "",
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                )
                i?.director?.let {
                    Spacer(Modifier.height(12.dp))
                    Text("Yönetmen: $it", color = Muted)
                }
                i?.cast?.let {
                    Spacer(Modifier.height(4.dp))
                    Text("Oyuncular: $it", color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// =============================== DİZİ DETAYI ===============================
@Composable
fun SeriesDetailScreen(series: Series) {
    var reload by remember { mutableIntStateOf(0) }
    val state by produceState<Load<SeriesInfo>>(Load.Loading, reload) {
        value = Load.Loading
        value = load { Graph.repo.seriesInfo(series) }
    }
    Box(Modifier.fillMaxSize()) {
        when (val s = state) {
            is Load.Loading -> LoadingBox("Bölümler yükleniyor…")
            is Load.Err -> ErrorBox(s.message) { reload++ }
            is Load.Ok -> SeriesDetailContent(series, s.data)
        }
    }
}

@Composable
private fun SeriesDetailContent(series: Series, info: SeriesInfo) {
    val context = LocalContext.current
    val store = Graph.store
    val accountId = Graph.repo.account?.id.orEmpty()
    val favs by store.favorites.collectAsState()
    val favK = favKey("series", accountId, series.id)

    val historyList by store.history.collectAsState()
    val resume = historyList.firstOrNull { it.key == "series:$accountId:${series.id}" }

    val seasons = remember(info) { info.seasons.keys.sorted() }
    var season by rememberSaveable {
        mutableIntStateOf(resume?.season?.takeIf { it in info.seasons } ?: seasons.firstOrNull() ?: 1)
    }
    val episodes = info.seasons[season].orEmpty()

    // Oynatıcıdan dönünce "kaldığın yer" bilgilerini tazele
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val positions = remember(episodes, tick) {
        episodes.associate { it.id to store.position(episodeKey(accountId, it)) }
    }
    val firstFocus = rememberInitialFocus()

    Box(Modifier.fillMaxSize()) {
        Backdrop(info.backdrop ?: series.cover)
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 56.dp, vertical = 36.dp)
        ) {
            Row {
                Box(
                    Modifier
                        .width(150.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(PanelLight)
                ) {
                    AsyncImage(
                        model = series.cover,
                        contentDescription = series.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.width(28.dp))
                Column(Modifier.weight(1f)) {
                    Text(series.name, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, maxLines = 2)
                    val meta = listOfNotNull(
                        series.rating?.takeIf { it != "0" }?.let { "★ $it" },
                        info.genre,
                        if (seasons.isNotEmpty()) "${seasons.size} sezon" else null,
                    ).joinToString("   ·   ")
                    if (meta.isNotBlank()) Text(meta, color = Muted)
                    Spacer(Modifier.height(10.dp))
                    (info.plot ?: series.plot)?.let {
                        Text(it, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val resumeEps = if (resume != null) allEpisodes(info) else null
                        val resumeIndex = resumeEps?.indexOfFirst { it.id == resume?.episodeId } ?: -1
                        if (resume != null && resumeEps != null && resumeIndex >= 0) {
                            val pos = if (resume.positionMs > 0) " (${formatPosition(resume.positionMs)})" else ""
                            TvButton(
                                "▶ Devam et: S${resume.season} B${resume.episode}$pos",
                                modifier = Modifier.focusRequester(firstFocus),
                            ) {
                                season = resume.season
                                context.play(
                                    episodePlayItems(accountId, series, resumeEps),
                                    resumeIndex,
                                )
                            }
                        }
                        TvButton(if (favK in favs) "★ Favorilerden çıkar" else "☆ Favorilere ekle") {
                            store.toggleFavorite(favK)
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            if (seasons.isEmpty()) {
                Text("Bu dizi için bölüm bulunamadı.", color = Muted)
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(4.dp),
                ) {
                    items(seasons) { s ->
                        TvButton(
                            "Sezon $s",
                            modifier = if (s == season && resume == null) Modifier.focusRequester(firstFocus) else Modifier,
                            selected = s == season,
                        ) { season = s }
                    }
                }
                Spacer(Modifier.height(12.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(4.dp),
                ) {
                    itemsIndexed(episodes) { index, ep ->
                        EpisodeRow(ep, positions[ep.id] ?: 0L) {
                            // Tüm sezonları sıraya koy: sezon sonunda "Sonraki bölüm" yeni sezona geçsin
                            val all = allEpisodes(info)
                            val start = all.indexOfFirst { it.id == ep.id }.takeIf { it >= 0 }
                            if (start != null) {
                                context.play(episodePlayItems(accountId, series, all), start)
                            } else {
                                context.play(episodePlayItems(accountId, series, episodes), index)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun episodeKey(accountId: String, ep: Episode) = "ep:$accountId:${ep.id}"

/** Bir sezonun bölümlerini oynatıcı kuyruğuna çevirir (sonraki bölüm ve "izlemeye devam et" için). */
/** Tüm sezonların bölümleri, sezon ve bölüm sırasıyla. */
fun allEpisodes(info: SeriesInfo): List<Episode> =
    info.seasons.toSortedMap().values.flatMap { list -> list.sortedBy { it.episode } }

fun episodePlayItems(accountId: String, series: Series, episodes: List<Episode>): List<PlayItem> =
    episodes.map {
        PlayItem(
            title = it.title,
            url = it.url,
            isLive = false,
            resumeKey = episodeKey(accountId, it),
            subtitle = "S${it.season} B${it.episode}",
            meta = WatchMeta(
                kind = "series",
                id = series.id,
                title = series.name,
                image = series.cover,
                episodeId = it.id,
                season = it.season,
                episode = it.episode,
                episodeTitle = it.title,
            ),
        )
    }

@Composable
private fun EpisodeRow(ep: Episode, position: Long, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(84.dp),
        color = Panel.copy(alpha = 0.85f),
        focusScale = 1.02f,
    ) { _ ->
        Row(
            Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = 112.dp, height = 63.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(PanelLight),
                contentAlignment = Alignment.Center,
            ) {
                Text(ep.episode.toString(), color = Muted)
                if (!ep.image.isNullOrBlank()) {
                    AsyncImage(
                        model = ep.image,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("${ep.episode}. ${ep.title}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ep.plot?.let {
                    Text(it, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (position > 0) {
                Spacer(Modifier.width(12.dp))
                Text("▶ ${formatPosition(position)}", color = Gold, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
