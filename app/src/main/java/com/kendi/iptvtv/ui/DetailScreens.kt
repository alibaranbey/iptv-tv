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
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxHeight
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

/** Fragmanı YouTube uygulamasında (yoksa tarayıcıda) açar. */
private fun openTrailer(context: android.content.Context, trailer: String) {
    val url = if (trailer.startsWith("http")) trailer else "https://www.youtube.com/watch?v=$trailer"
    try {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
    } catch (e: Exception) {
        android.widget.Toast.makeText(context, "Fragmanı açacak bir uygulama bulunamadı", android.widget.Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun MetaRow(rating: String?, parts: List<String?>) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RatingBadge(rating)
        val text = parts.filterNotNull().filter { it.isNotBlank() }.joinToString("  ·  ")
        if (text.isNotBlank()) {
            Spacer(Modifier.width(10.dp))
            Text(text, color = Color(0xFFC7CFDB), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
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

    val info by produceState(Graph.repo.peekMovieInfo(movie.id), movie.id) {
        if (value == null) value = runCatching { Graph.repo.movieInfo(movie) }.getOrNull()
    }
    val firstFocus = rememberInitialFocus()

    fun playMovie() {
        context.play(
            listOf(
                PlayItem(
                    movie.name, movie.url, isLive = false, resumeKey = resumeKey,
                    meta = WatchMeta("movie", movie.id, movie.name, movie.poster, wideImage = info?.backdrop),
                )
            ),
            0,
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Ground)
    ) {
        val backdrop = info?.backdrop
        HeroBackdrop(backdrop ?: movie.poster, isPoster = backdrop == null, fallback = fallbackColor(movie.name))
        Column(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.62f)
                .padding(start = 48.dp, top = 40.dp, end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(movie.name, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 38.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            MetaRow(info?.rating ?: movie.rating, listOf(info?.year, info?.duration?.let { durationLabel(it) }, info?.genre))
            val i = info
            val people = listOfNotNull(i?.director?.let { "Yönetmen: $it" }, i?.cast?.let { "Oyuncular: $it" }).joinToString("   ")
            if (people.isNotBlank()) Text(people, color = Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                i?.plot ?: if (Graph.repo.account?.type == com.kendi.iptvtv.data.AccountType.XTREAM && i == null) "Bilgiler yükleniyor…" else "",
                color = Color(0xFFD7DEEA),
                fontSize = 15.sp,
                lineHeight = 22.sp,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (position > 0) {
                    TvButton("▶  Devam et · ${formatPosition(position)}", modifier = Modifier.focusRequester(firstFocus)) { playMovie() }
                    TvButton("Baştan izle") {
                        store.savePosition(resumeKey, 0)
                        position = 0
                        playMovie()
                    }
                } else {
                    TvButton("▶  Oynat", modifier = Modifier.focusRequester(firstFocus)) { playMovie() }
                }
                i?.trailer?.takeIf { it.isNotBlank() }?.let { t -> TvButton("Fragman") { openTrailer(context, t) } }
                TvButton(if (favK in favs) "★ Favoride" else "☆ Favori") { store.toggleFavorite(favK) }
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
    Box(
        Modifier
            .fillMaxSize()
            .background(Ground)
    ) {
        when (val s = state) {
            is Load.Loading -> {
                HeroBackdrop(series.backdrop ?: series.cover, isPoster = series.backdrop == null, fallback = fallbackColor(series.name))
                LoadingBox("Bölümler yükleniyor…")
            }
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
    val backdrop = info.backdrop ?: series.backdrop

    // Oynatıcıdan dönünce "kaldığın yer" bilgilerini tazele
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val positions = remember(episodes, tick) {
        episodes.associate { it.id to store.position(episodeKey(accountId, it)) }
    }
    val firstFocus = rememberInitialFocus()

    fun playFrom(ep: Episode) {
        val all = allEpisodes(info)
        val start = all.indexOfFirst { it.id == ep.id }
        context.play(episodePlayItems(accountId, series, all, backdrop), start.coerceAtLeast(0))
    }

    Box(Modifier.fillMaxSize()) {
        HeroBackdrop(backdrop ?: series.cover, isPoster = backdrop == null, fallback = fallbackColor(series.name))
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 48.dp, top = 30.dp, bottom = 20.dp)
        ) {
            Column(
                Modifier.fillMaxWidth(0.64f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(series.name, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 38.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                MetaRow(info.rating ?: series.rating, listOf(info.year ?: series.year, info.genre ?: series.genre, if (seasons.isNotEmpty()) "${seasons.size} sezon" else null))
                info.cast?.takeIf { it.isNotBlank() }?.let {
                    Text("Oyuncular: $it", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                (info.plot ?: series.plot)?.let {
                    Text(it, color = Color(0xFFD7DEEA), fontSize = 14.sp, lineHeight = 20.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val resumeEps = if (resume != null) allEpisodes(info) else null
                    val resumeIndex = resumeEps?.indexOfFirst { it.id == resume?.episodeId } ?: -1
                    val firstEp = allEpisodes(info).firstOrNull()
                    if (resume != null && resumeEps != null && resumeIndex >= 0) {
                        TvButton(
                            "▶  Devam et · S${resume.season} B${resume.episode}",
                            modifier = Modifier.focusRequester(firstFocus),
                        ) {
                            season = resume.season
                            context.play(episodePlayItems(accountId, series, resumeEps, backdrop), resumeIndex)
                        }
                    } else if (firstEp != null) {
                        TvButton("▶  İzlemeye başla", modifier = Modifier.focusRequester(firstFocus)) { playFrom(firstEp) }
                    }
                    info.trailer?.takeIf { it.isNotBlank() }?.let { t -> TvButton("Fragman") { openTrailer(context, t) } }
                    TvButton(if (favK in favs) "★ Favoride" else "☆ Favori") { store.toggleFavorite(favK) }
                }
            }

            Spacer(Modifier.height(18.dp))
            if (seasons.isEmpty()) {
                Text("Bu dizi için bölüm bulunamadı.", color = Muted)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp),
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        items(seasons) { sn ->
                            SeasonPill("Sezon $sn", selected = sn == season) { season = sn }
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("${episodes.size} bölüm", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(end = 48.dp))
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(start = 2.dp, end = 48.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    itemsIndexed(episodes) { _, ep ->
                        EpisodeCard(ep, positions[ep.id] ?: 0L, ep.image ?: backdrop ?: series.cover) { playFrom(ep) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeasonPill(label: String, selected: Boolean, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        color = Color.White.copy(alpha = 0.12f),
        focusedColor = FocusBlue,
        selected = selected,
        selectedColor = Color.White,
        shape = RoundedCornerShape(50),
        focusScale = 1.06f,
    ) { focused ->
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected && !focused) Color(0xFF0B0F17) else Color.White,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun EpisodeCard(ep: Episode, position: Long, image: String?, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.width(236.dp),
        color = Color.Transparent,
        focusedColor = Color.Transparent,
        focusScale = 1.05f,
    ) { focused ->
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(fallbackColor(ep.title))
            ) {
                if (!image.isNullOrBlank()) {
                    AsyncImage(
                        model = image,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Text(
                    "B${ep.episode}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xA6000000))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
                ep.duration?.let { durationLabel(it) }?.let {
                    Text(
                        it,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xA6000000))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                if (position > 0) {
                    Text(
                        "▶ ${formatPosition(position)}",
                        fontSize = 11.sp,
                        color = Gold,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xA6000000))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                ep.title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (focused) Color.White else Color(0xFFD7DEEA),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
            )
            Text(
                ep.plot.orEmpty(),
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = Muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .height(32.dp)
                    .padding(horizontal = 2.dp),
            )
        }
    }
}

private fun episodeKey(accountId: String, ep: Episode) = "ep:$accountId:${ep.id}"

/** Bir sezonun bölümlerini oynatıcı kuyruğuna çevirir (sonraki bölüm ve "izlemeye devam et" için). */
/** Tüm sezonların bölümleri, sezon ve bölüm sırasıyla. */
fun allEpisodes(info: SeriesInfo): List<Episode> =
    info.seasons.toSortedMap().values.flatMap { list -> list.sortedBy { it.episode } }

fun episodePlayItems(accountId: String, series: Series, episodes: List<Episode>, backdrop: String? = series.backdrop): List<PlayItem> =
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
                wideImage = it.image ?: backdrop,
            ),
        )
    }

