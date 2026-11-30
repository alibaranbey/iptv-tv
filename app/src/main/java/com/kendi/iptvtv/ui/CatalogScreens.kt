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
import coil.compose.AsyncImage
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.CAT_ALL
import com.kendi.iptvtv.data.CAT_FAV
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
            onOpen = { nav.push(Screen.SeriesDetail(it)) },
        )
    }
}

/** Solda kategoriler, sağda afiş ızgarası. Filmler ve diziler için ortak. */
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
    onOpen: (T) -> Unit,
) {
    val store = Graph.store
    val accountId = Graph.repo.account?.id.orEmpty()
    val favs by store.favorites.collectAsState()

    var selectedCat by rememberSaveable { mutableStateOf(CAT_ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var lastOpened by rememberSaveable { mutableStateOf<String?>(null) }
    var lastFilter by rememberSaveable { mutableStateOf("$CAT_ALL|") }
    val gridState = rememberLazyGridState()
    val catFocus = remember { FocusRequester() }
    val itemFocus = remember { FocusRequester() }

    // Detaydan geri dönüldüyse son açılan afişe, değilse seçili kategoriye odaklan
    LaunchedEffect(Unit) {
        delay(150)
        val restored = lastOpened != null && runCatching { itemFocus.requestFocus() }.isSuccess
        if (!restored) runCatching { catFocus.requestFocus() }
    }

    val counts = remember(allItems) { allItems.groupingBy(categoryOf).eachCount() }
    val favCount = remember(allItems, favs) { allItems.count { favKey(favType, accountId, idOf(it)) in favs } }
    val list = remember(allItems, selectedCat, query, favs) {
        val base = when (selectedCat) {
            CAT_ALL -> allItems
            CAT_FAV -> allItems.filter { favKey(favType, accountId, idOf(it)) in favs }
            else -> allItems.filter { categoryOf(it) == selectedCat }
        }
        val q = query.trim()
        if (q.isEmpty()) base else base.filter { nameOf(it).contains(q, ignoreCase = true) }
    }
    val catName = when (selectedCat) {
        CAT_ALL -> "Tümü"
        CAT_FAV -> "Favoriler"
        else -> categories.firstOrNull { it.id == selectedCat }?.name ?: ""
    }

    LaunchedEffect(selectedCat, query) {
        val k = "$selectedCat|$query"
        if (k != lastFilter) {
            lastFilter = k
            gridState.scrollToItem(0)
        }
    }

    Row(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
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
            modifier = Modifier
                .weight(0.26f)
                .fillMaxHeight(),
        )
        Column(
            Modifier
                .weight(0.74f)
                .fillMaxHeight()
        ) {
            Text("$catName (${list.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            if (list.isEmpty()) {
                Text(
                    if (selectedCat == CAT_FAV) "Henüz favori yok. Bir afişte OK tuşunu basılı tutarak ekleyebilirsiniz."
                    else "Sonuç bulunamadı.",
                    color = Muted,
                )
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                state = gridState,
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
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
) {
    FocusCard(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth(),
        focusScale = 1.08f,
    ) { focused ->
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .background(PanelLight)
            ) {
                if (image.isNullOrBlank()) {
                    Text(
                        title,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(10.dp),
                        textAlign = TextAlign.Center,
                        color = Muted,
                    )
                } else {
                    AsyncImage(
                        model = image,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (isFav) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .background(Color(0x99000000), MaterialTheme.shapes.small)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) { Text("★", color = Gold) }
                }
            }
            Text(
                title,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                maxLines = if (focused) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
