package com.kendi.iptvtv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.CAT_ALL
import com.kendi.iptvtv.data.CAT_FAV
import com.kendi.iptvtv.data.Category
import com.kendi.iptvtv.data.EpgItem
import com.kendi.iptvtv.data.LiveChannel
import com.kendi.iptvtv.data.favKey
import com.kendi.iptvtv.player.PlayItem
import com.kendi.iptvtv.player.play
import kotlinx.coroutines.delay

@Composable
fun LiveScreen() {
    val repo = Graph.repo
    var reload by remember { mutableIntStateOf(0) }
    val state by produceState<Load<Pair<List<Category>, List<LiveChannel>>>>(Load.Loading, reload) {
        value = Load.Loading
        value = load { repo.liveCategories() to repo.liveChannels() }
    }
    when (val s = state) {
        is Load.Loading -> LoadingBox("Kanallar yükleniyor…")
        is Load.Err -> ErrorBox(s.message) { reload++ }
        is Load.Ok -> LiveContent(s.data.first, s.data.second)
    }
}

@Composable
private fun LiveContent(categories: List<Category>, channels: List<LiveChannel>) {
    val context = LocalContext.current
    val store = Graph.store
    val accountId = Graph.repo.account?.id.orEmpty()
    val favs by store.favorites.collectAsState()

    var selectedCat by rememberSaveable { mutableStateOf(CAT_ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var focused by remember { mutableStateOf<LiveChannel?>(null) }
    val listState = rememberLazyListState()
    val catFocus = rememberInitialFocus()

    val counts = remember(channels) { channels.groupingBy { it.categoryId }.eachCount() }
    val favCount = remember(channels, favs) { channels.count { favKey("live", accountId, it.id) in favs } }
    val list = remember(channels, selectedCat, query, favs) {
        val base = when (selectedCat) {
            CAT_ALL -> channels
            CAT_FAV -> channels.filter { favKey("live", accountId, it.id) in favs }
            else -> channels.filter { it.categoryId == selectedCat }
        }
        val q = query.trim()
        if (q.isEmpty()) base else base.filter { it.name.contains(q, ignoreCase = true) }
    }
    val catName = when (selectedCat) {
        CAT_ALL -> "Tüm kanallar"
        CAT_FAV -> "Favoriler"
        else -> categories.firstOrNull { it.id == selectedCat }?.name ?: ""
    }

    LaunchedEffect(selectedCat, query) { listState.scrollToItem(0) }

    Row(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        CategoryColumn(
            title = "Canlı TV",
            categories = categories,
            counts = counts,
            totalCount = channels.size,
            favCount = favCount,
            selected = selectedCat,
            onSelect = { selectedCat = it },
            query = query,
            onQueryChange = { query = it },
            selectedFocus = catFocus,
            modifier = Modifier
                .weight(0.27f)
                .fillMaxHeight(),
        )

        Column(
            Modifier
                .weight(0.40f)
                .fillMaxHeight()
        ) {
            Text("$catName (${list.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            if (list.isEmpty()) {
                Text(
                    if (selectedCat == CAT_FAV) "Henüz favori kanal yok. Bir kanalda OK tuşunu basılı tutarak ekleyebilirsiniz."
                    else "Kanal bulunamadı.",
                    color = Muted,
                )
            }
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(4.dp),
            ) {
                itemsIndexed(list) { index, ch ->
                    val key = favKey("live", accountId, ch.id)
                    ChannelRow(
                        channel = ch,
                        isFav = key in favs,
                        onFocus = { focused = ch },
                        onClick = {
                            context.play(
                                list.map { PlayItem(it.name, it.url, isLive = true, subtitle = it.num.toString()) },
                                index,
                            )
                        },
                        onLongClick = { store.toggleFavorite(key) },
                    )
                }
            }
        }

        ChannelInfoPanel(
            channel = focused,
            isFav = focused?.let { favKey("live", accountId, it.id) in favs } ?: false,
            onToggleFav = { focused?.let { store.toggleFavorite(favKey("live", accountId, it.id)) } },
            modifier = Modifier
                .weight(0.33f)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun ChannelRow(
    channel: LiveChannel,
    isFav: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    FocusCard(
        onClick = onClick,
        onLongClick = onLongClick,
        onFocused = onFocus,
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp),
        color = Color.Transparent,
        focusScale = 1.02f,
    ) { _ ->
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(channel.num.toString(), color = Muted, modifier = Modifier.width(52.dp), maxLines = 1)
            Box(
                Modifier
                    .size(width = 64.dp, height = 40.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0x22FFFFFF)),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = channel.logo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(14.dp))
            Text(
                channel.name,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isFav) FavStar()
        }
    }
}

@Composable
private fun ChannelInfoPanel(
    channel: LiveChannel?,
    isFav: Boolean,
    onToggleFav: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Panel)
            .padding(24.dp)
    ) {
        if (channel == null) {
            Text("Bir kanal seçin", color = Muted)
        } else {
            ChannelDetails(channel, isFav, onToggleFav)
        }
    }
}

@Composable
private fun ChannelDetails(channel: LiveChannel, isFav: Boolean, onToggleFav: () -> Unit) {
    Column {
        val epg by produceState<List<EpgItem>?>(null, channel.id) {
            value = null
            delay(350) // hızlı gezinirken her kanal için istek atmamak için
            value = runCatching { Graph.repo.shortEpg(channel) }.getOrDefault(emptyList())
        }

        AsyncImage(
            model = channel.logo,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .height(90.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(channel.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2)
        Spacer(Modifier.height(12.dp))
        TvButton(if (isFav) "★ Favorilerden çıkar" else "☆ Favorilere ekle", onClick = onToggleFav)
        Spacer(Modifier.height(20.dp))
        Text("Yayın akışı", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))

        val items = epg
        Column(Modifier.verticalScroll(rememberScrollState())) {
            when {
                items == null -> Text("Yükleniyor…", color = Muted)
                items.isEmpty() -> Text("Yayın akışı bilgisi yok.", color = Muted)
                else -> {
                    val now = System.currentTimeMillis()
                    items.forEach { item -> EpgRow(item, isNow = item.start <= now) }
                }
            }
        }
    }
}

@Composable
private fun EpgRow(item: EpgItem, isNow: Boolean) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${formatTime(item.start)} - ${formatTime(item.end)}",
                color = if (isNow) Accent else Muted,
                style = MaterialTheme.typography.bodySmall,
            )
            if (isNow) {
                Spacer(Modifier.width(8.dp))
                Text("ŞİMDİ", color = Accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        }
        Text(item.title, fontWeight = if (isNow) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2)
        if (isNow) {
            val now = System.currentTimeMillis()
            val total = (item.end - item.start).coerceAtLeast(1)
            val progress = ((now - item.start).toFloat() / total).coerceIn(0f, 1f)
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
                color = Accent,
                trackColor = PanelLight,
            )
            if (item.description.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(item.description, color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 4)
            }
        }
    }
}
