package com.kendi.iptvtv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import coil.compose.AsyncImage
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.CAT_ALL
import com.kendi.iptvtv.data.CAT_FAV
import com.kendi.iptvtv.data.CAT_NEW
import com.kendi.iptvtv.data.MovieInfo
import com.kendi.iptvtv.data.Category
import com.kendi.iptvtv.data.Movie
import com.kendi.iptvtv.data.Series
import com.kendi.iptvtv.data.favKey
import kotlinx.coroutines.delay

@Composable
fun MoviesScreen(nav: Nav) {
    val repo = Graph.repo
    val initial = remember { repo.peekMovies() }
    var reload by remember { mutableIntStateOf(0) }
    val state by produceState<Load<Pair<List<Category>, List<Movie>>>>(
        initial?.let { Load.Ok(it) } ?: Load.Loading,
        reload,
    ) {
        if (reload == 0 && initial != null) return@produceState
        value = Load.Loading
        value = load { repo.movieCategories() to repo.movies() }
    }
    when (val s = state) {
        is Load.Loading -> LoadingBox("Filmler yükleniyor…")
        is Load.Err -> ErrorBox(s.message) { reload++ }
        is Load.Ok -> PosterBrowser<Movie>(
            title = "Filmler",
            favType = "movie",
            categories = s.data.first,
            allItems = s.data.second,
            idOf = { it.id },
            nameOf = { it.name },
            imageOf = { it.poster },
            categoryOf = { it.categoryId },
            addedOf = { it.added },
            heroOf = { m, info -> Hero(m.name, (info as? MovieInfo)?.backdrop, m.poster, m.rating, listOfNotNull((info as? MovieInfo)?.year, (info as? MovieInfo)?.genre, (info as? MovieInfo)?.duration?.let { durationLabel(it) }), (info as? MovieInfo)?.plot) },
            loadInfo = { Graph.repo.movieInfo(it) },
            onOpen = { nav.push(Screen.MovieDetail(it)) },
        )
    }
}

@Composable
fun SeriesScreen(nav: Nav) {
    val repo = Graph.repo
    val initial = remember { repo.peekSeries() }
    var reload by remember { mutableIntStateOf(0) }
    val state by produceState<Load<Pair<List<Category>, List<Series>>>>(
        initial?.let { Load.Ok(it) } ?: Load.Loading,
        reload,
    ) {
        if (reload == 0 && initial != null) return@produceState
        value = Load.Loading
        value = load { repo.seriesCategories() to repo.series() }
    }
    when (val s = state) {
        is Load.Loading -> LoadingBox("Diziler yükleniyor…")
        is Load.Err -> ErrorBox(s.message) { reload++ }
        is Load.Ok -> PosterBrowser<Series>(
            title = "Diziler",
            favType = "series",
            categories = s.data.first,
            allItems = s.data.second,
            idOf = { it.id },
            nameOf = { it.name },
            imageOf = { it.cover },
            categoryOf = { it.categoryId },
            addedOf = { it.added },
            heroOf = { sr, _ -> Hero(sr.name, sr.backdrop, sr.cover, sr.rating, listOfNotNull(sr.year, sr.genre), sr.plot) },
            loadInfo = null,
            onOpen = { nav.push(Screen.SeriesDetail(it)) },
        )
    }
}

/** Üstteki büyük alanda gösterilecek bilgiler. */
data class Hero(
    val title: String,
    val backdrop: String?,
    val poster: String?,
    val rating: String?,
    val meta: List<String>,
    val plot: String?,
)

/** "01:42:10" ya da "102 dk" gibi süreleri "1 sa 42 dk" biçimine çevirir. */
fun durationLabel(raw: String): String? {
    val parts = raw.trim().split(":").mapNotNull { it.toIntOrNull() }
    val minutes = when {
        parts.size == 3 -> parts[0] * 60 + parts[1]
        parts.size == 2 -> parts[0]
        else -> raw.filter { it.isDigit() }.toIntOrNull() ?: return null
    }
    if (minutes <= 0) return null
    return if (minutes >= 60) "${minutes / 60} sa ${minutes % 60} dk" else "$minutes dk"
}

/**
 * Solda kategoriler; sağda üstte seçili içeriğin büyük görseli ve bilgileri, altında afiş ızgarası.
 * Filmler ve diziler için ortak.
 */
@Composable
private fun <T> PosterBrowser(
    title: String,
    favType: String,
    categories: List<Category>,
    allItems: List<T>,
    idOf: (T) -> String,
    nameOf: (T) -> String,
    imageOf: (T) -> String?,
    categoryOf: (T) -> String,
    addedOf: (T) -> Long,
    heroOf: (T, Any?) -> Hero,
    loadInfo: (suspend (T) -> Any?)?,
    onOpen: (T) -> Unit,
) {
    val store = Graph.store
    val accountId = Graph.repo.account?.id.orEmpty()
    val favs by store.favorites.collectAsState()

    var selectedCat by rememberSaveable { mutableStateOf(CAT_ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var lastOpened by rememberSaveable { mutableStateOf<String?>(null) }
    var focusedId by rememberSaveable { mutableStateOf<String?>(null) }
    var lastFilter by rememberSaveable { mutableStateOf("$CAT_ALL|") }
    val gridState = rememberLazyGridState()
    val catFocus = remember { FocusRequester() }
    val itemFocus = remember { FocusRequester() }
    val now by rememberNow()

    // Detaydan geri dönüldüyse son açılan afişe, değilse seçili kategoriye odaklan
    LaunchedEffect(Unit) {
        delay(150)
        val restored = lastOpened != null && runCatching { itemFocus.requestFocus() }.isSuccess
        if (!restored) runCatching { catFocus.requestFocus() }
    }

    val counts = remember(allItems) { allItems.groupingBy(categoryOf).eachCount() }
    val favCount = remember(allItems, favs) { allItems.count { favKey(favType, accountId, idOf(it)) in favs } }
    val newest = remember(allItems) {
        if (allItems.any { addedOf(it) > 0 }) allItems.sortedByDescending(addedOf).take(100) else emptyList()
    }
    val list = remember(allItems, selectedCat, query, favs, newest) {
        val base = when (selectedCat) {
            CAT_ALL -> allItems
            CAT_FAV -> allItems.filter { favKey(favType, accountId, idOf(it)) in favs }
            CAT_NEW -> newest
            else -> allItems.filter { categoryOf(it) == selectedCat }
        }
        val q = query.trim()
        if (q.isEmpty()) base else base.filter { nameOf(it).contains(q, ignoreCase = true) }
    }
    val catName = when (selectedCat) {
        CAT_ALL -> "Tümü"
        CAT_FAV -> "Favoriler"
        CAT_NEW -> "Yeni eklenenler"
        else -> categories.firstOrNull { it.id == selectedCat }?.name ?: ""
    }
    val focusedItem = focusedId?.let { id -> allItems.firstOrNull { idOf(it) == id } } ?: list.firstOrNull()

    LaunchedEffect(selectedCat, query) {
        val k = "$selectedCat|$query"
        if (k != lastFilter) {
            lastFilter = k
            gridState.scrollToItem(0)
        }
    }

    // Seçili içeriğin ayrıntısı (film: arka plan ve özet) kısa bir beklemeden sonra yüklenir
    val info by produceState<Any?>(null, focusedItem?.let(idOf)) {
        value = null
        val item = focusedItem ?: return@produceState
        val loader = loadInfo ?: return@produceState
        delay(450)
        value = runCatching { loader(item) }.getOrNull()
    }

    Row(
        Modifier
            .fillMaxSize()
            .background(Ground)
    ) {
        Column(
            Modifier
                .width(250.dp)
                .fillMaxHeight()
                .background(Color(0xFF0D121C))
                .padding(horizontal = 14.dp, vertical = 20.dp)
        ) {
            CategoryColumn(
                title = title,
                categories = categories,
                counts = counts,
                totalCount = allItems.size,
                favCount = favCount,
                selected = selectedCat,
                onSelect = { selectedCat = it },
                query = query,
                onQueryChange = { query = it },
                selectedFocus = catFocus,
                extra = if (newest.isNotEmpty()) listOf(Category(CAT_NEW, "Yeni eklenenler") to newest.size) else emptyList(),
                modifier = Modifier.fillMaxSize(),
            )
        }

        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            // ---------- Büyük üst alan ----------
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(212.dp)
            ) {
                val hero = focusedItem?.let { heroOf(it, info) }
                val bg = hero?.backdrop
                HeroBackdrop(bg ?: hero?.poster, isPoster = bg == null, fallback = fallbackColor(hero?.title.orEmpty()))
                Column(
                    Modifier
                        .padding(start = 32.dp, top = 22.dp, end = 32.dp)
                        .fillMaxWidth(0.62f)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(catName.uppercase(), color = Color(0xFF8FB8FF), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(10.dp))
                        Text(formatTime(now), color = Muted, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(hero?.title ?: "Bir içerik seçin", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RatingBadge(hero?.rating)
                        val meta = hero?.meta.orEmpty().filter { it.isNotBlank() }.joinToString("  ·  ")
                        if (meta.isNotBlank()) {
                            Spacer(Modifier.width(8.dp))
                            Text(meta, color = Color(0xFFC7CFDB), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        hero?.plot.orEmpty(),
                        color = Color(0xFFC7CFDB),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                Modifier.padding(start = 32.dp, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(catName, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text("${list.size} içerik  ·  OK: ayrıntılar  ·  OK basılı: favori", color = Muted, fontSize = 11.sp)
            }
            if (list.isEmpty()) {
                Text(
                    if (selectedCat == CAT_FAV) "Henüz favori yok. Bir afişte OK tuşunu basılı tutarak ekleyebilirsiniz."
                    else "Sonuç bulunamadı.",
                    color = Muted,
                    modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                )
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(116.dp),
                state = gridState,
                contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 10.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(list) { item ->
                    val id = idOf(item)
                    val key = favKey(favType, accountId, id)
                    PosterCard(
                        title = nameOf(item),
                        image = imageOf(item),
                        isFav = key in favs,
                        onClick = {
                            lastOpened = id
                            onOpen(item)
                        },
                        onLongClick = { store.toggleFavorite(key) },
                        onFocused = { focusedId = id },
                        modifier = if (id == lastOpened) Modifier.focusRequester(itemFocus) else Modifier,
                    )
                }
            }
        }
    }
}

@Composable
fun PosterCard(
    title: String,
    image: String?,
    isFav: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: (() -> Unit)? = null,
) {
    FocusCard(
        onClick = onClick,
        onLongClick = onLongClick,
        onFocused = onFocused,
        modifier = modifier.fillMaxWidth(),
        color = Color.Transparent,
        focusedColor = Color.Transparent,
        focusScale = 1.07f,
    ) { focused ->
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(10.dp))
            ) {
                ArtImage(image, title, Modifier.fillMaxSize(), fallbackColor(title))
                if (isFav) {
                    Text(
                        "★",
                        color = Gold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x99000000))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            Text(
                title,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.sp,
                color = if (focused) Color.White else Muted,
            )
        }
    }
}
