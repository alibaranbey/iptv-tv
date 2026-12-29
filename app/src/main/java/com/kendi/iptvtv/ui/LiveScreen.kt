package com.kendi.iptvtv.ui

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.CAT_ALL
import com.kendi.iptvtv.data.CAT_FAV
import com.kendi.iptvtv.data.CAT_RECENT
import com.kendi.iptvtv.data.Category
import com.kendi.iptvtv.data.EpgItem
import com.kendi.iptvtv.data.LiveChannel
import com.kendi.iptvtv.data.favKey
import com.kendi.iptvtv.player.PlayItem
import com.kendi.iptvtv.player.play
import com.kendi.iptvtv.player.startMultiView
import kotlinx.coroutines.delay

@Composable
fun LiveScreen(startInGuide: Boolean = false) {
    val repo = Graph.repo
    var reload by remember { mutableIntStateOf(0) }
    val state by produceState<Load<Pair<List<Category>, List<LiveChannel>>>>(Load.Loading, reload) {
        value = Load.Loading
        value = load { repo.liveCategories() to repo.liveChannels() }
    }
    when (val s = state) {
        is Load.Loading -> LoadingBox("Kanallar yükleniyor…")
        is Load.Err -> ErrorBox(s.message) { reload++ }
        is Load.Ok -> LiveContent(s.data.first, s.data.second, startInGuide)
    }
}

fun LiveChannel.toPlayItem() = PlayItem(
    title = name,
    url = url,
    isLive = true,
    subtitle = num.toString(),
    channelId = id,
    logo = logo,
)

/** Arşivdeki bir programı açar. */
fun Context.playArchive(channel: LiveChannel, item: EpgItem) {
    val url = Graph.repo.catchupUrl(channel, item)
    if (url == null) {
        Toast.makeText(this, "Bu program arşivde yok.", Toast.LENGTH_SHORT).show()
        return
    }
    play(
        listOf(
            PlayItem(
                title = item.title.ifBlank { channel.name },
                url = url,
                isLive = false,
                subtitle = "${channel.name} · ${formatDayShort(item.start)} ${formatTime(item.start)}",
                channelId = channel.id,
                logo = channel.logo,
            )
        ),
        0,
    )
}

@Composable
private fun LiveContent(categories: List<Category>, channels: List<LiveChannel>, startInGuide: Boolean) {
    val context = LocalContext.current
    val store = Graph.store
    val accountId = Graph.repo.account?.id.orEmpty()
    val favs by store.favorites.collectAsState()
    val recents by store.recentLive.collectAsState()
    val favOrder by store.favoriteOrder.collectAsState()
    var movingId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    var selectedCat by rememberSaveable { mutableStateOf(CAT_ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var focusedId by rememberSaveable { mutableStateOf<String?>(null) }
    var guide by rememberSaveable { mutableStateOf(startInGuide) }
    var restoreFocus by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val catFocus = rememberInitialFocus()
    val rowFocus = remember { FocusRequester() }

    val byId = remember(channels) { channels.associateBy { it.id } }
    val recentList = remember(recents, byId, accountId) {
        recents.mapNotNull { k -> if (k.substringBefore('|') == accountId) byId[k.substringAfter('|')] else null }
    }
    val counts = remember(channels) { channels.groupingBy { it.categoryId }.eachCount() }
    val favCount = remember(channels, favs) { channels.count { favKey("live", accountId, it.id) in favs } }
    val list = remember(channels, selectedCat, query, favs, recentList, favOrder) {
        val base = when (selectedCat) {
            CAT_ALL -> channels
            CAT_FAV -> {
                val pos = favOrder.withIndex().associate { it.value to it.index }
                channels.filter { favKey("live", accountId, it.id) in favs }
                    .sortedBy { pos[favKey("live", accountId, it.id)] ?: Int.MAX_VALUE }
            }
            CAT_RECENT -> recentList
            else -> channels.filter { it.categoryId == selectedCat }
        }
        val q = query.trim()
        if (q.isEmpty()) base else base.filter { it.name.contains(q, ignoreCase = true) }
    }
    val catName = when (selectedCat) {
        CAT_ALL -> "Tümü"
        CAT_FAV -> "Favoriler"
        CAT_RECENT -> "Son izlenenler"
        else -> categories.firstOrNull { it.id == selectedCat }?.name ?: ""
    }
    val focused = focusedId?.let { id -> list.firstOrNull { it.id == id } } ?: list.firstOrNull()

    fun playAt(index: Int) {
        if (index in list.indices) context.play(list.map { it.toPlayItem() }, index)
    }

    if (guide) {
        // Ana sayfadaki "Yayın akışı" kutusundan gelindiyse Geri ana sayfaya döner
        BackHandler(enabled = !startInGuide) {
            guide = false
            restoreFocus = true
        }
        EpgGuide(
            channels = list,
            startIndex = list.indexOf(focused).coerceAtLeast(0),
            onPlayLive = { playAt(it) },
            onPlayArchive = { ch, item -> context.playArchive(ch, item) },
            onSelectChannel = { focusedId = it.id },
        )
        return
    }

    BackHandler(enabled = movingId != null) { movingId = null }
    LaunchedEffect(selectedCat) { if (selectedCat != CAT_FAV) movingId = null }

    fun moveFavorite(id: String, delta: Int) {
        val keys = list.map { favKey("live", accountId, it.id) }.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in keys.indices) return
        keys.add(to, keys.removeAt(from))
        // Listede olmayan (başka hesaplardaki) favorilerin sırası korunur
        store.setFavoriteOrder(keys + favOrder.filter { it !in keys })
        val first = listState.firstVisibleItemIndex
        val visible = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(2)
        scope.launch {
            when {
                to < first -> listState.scrollToItem(to)
                to > first + visible - 2 -> listState.scrollToItem((to - visible + 2).coerceAtLeast(0))
            }
        }
    }

    // Oynatıcıdan dönünce son izlenen kanal seçili gelsin: önizlemede küçük pencerede oynamaya devam eder
    val lastWatched = recents.firstOrNull()?.takeIf { it.substringBefore('|') == accountId }?.substringAfter('|')
    var handledLast by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(lastWatched) {
        if (lastWatched != null && lastWatched != handledLast) {
            handledLast = lastWatched
            if (list.any { it.id == lastWatched }) {
                focusedId = lastWatched
                restoreFocus = true
            }
        }
    }

    // Kategori veya arama değişince listenin başına dön (rehberden dönüşte değil)
    val filterKey = "$selectedCat|$query"
    var appliedFilter by rememberSaveable { mutableStateOf(filterKey) }
    LaunchedEffect(filterKey) {
        if (appliedFilter != filterKey) {
            appliedFilter = filterKey
            listState.scrollToItem(0)
        }
    }
    LaunchedEffect(restoreFocus) {
        if (restoreFocus) {
            val idx = list.indexOf(focused)
            if (idx >= 0) listState.scrollToItem((idx - 2).coerceAtLeast(0))
            delay(150)
            runCatching { rowFocus.requestFocus() }
            restoreFocus = false
        }
    }

    Row(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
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
            recentCount = recentList.size,
            modifier = Modifier
                .weight(0.23f)
                .fillMaxHeight(),
        )

        Column(
            Modifier
                .weight(0.39f)
                .fillMaxHeight()
        ) {
            Text(
                "${catName.uppercase()} · ${list.size} kanal",
                color = Muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 6.dp, top = 6.dp, bottom = 8.dp),
            )
            if (selectedCat == CAT_FAV && list.size > 1) {
                Text(
                    if (movingId != null) "▲ ▼ ile taşı · OK ile bırak" else "OK basılı tut: sırasını değiştir",
                    color = Gold,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(start = 6.dp, bottom = 6.dp),
                )
            }
            if (list.isEmpty()) {
                Text(
                    when (selectedCat) {
                        CAT_FAV -> "Henüz favori kanal yok. Bir kanalda OK tuşunu basılı tutarak ekleyebilirsiniz."
                        CAT_RECENT -> "Henüz kanal izlemediniz. İzlediğiniz kanallar burada sıralanır."
                        else -> "Kanal bulunamadı."
                    },
                    color = Muted,
                    modifier = Modifier.padding(6.dp),
                )
            }
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(5.dp),
                contentPadding = PaddingValues(4.dp),
            ) {
                itemsIndexed(list, key = { _, ch -> ch.id }) { index, ch ->
                    val key = favKey("live", accountId, ch.id)
                    val moving = movingId == ch.id
                    ChannelRow(
                        channel = ch,
                        isFav = key in favs,
                        moving = moving,
                        modifier = (if (ch.id == focused?.id) Modifier.focusRequester(rowFocus) else Modifier)
                            .onPreviewKeyEvent { e ->
                                if (!moving || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (e.key) {
                                    Key.DirectionUp -> { moveFavorite(ch.id, -1); true }
                                    Key.DirectionDown -> { moveFavorite(ch.id, 1); true }
                                    Key.DirectionLeft, Key.DirectionRight -> true
                                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                        if (e.nativeKeyEvent.repeatCount == 0) movingId = null
                                        true
                                    }
                                    else -> false
                                }
                            },
                        onFocus = { focusedId = ch.id },
                        onClick = { if (moving) movingId = null else playAt(index) },
                        onLongClick = {
                            if (selectedCat == CAT_FAV) movingId = ch.id else store.toggleFavorite(key)
                        },
                    )
                }
            }
        }

        ChannelPanel(
            channel = focused,
            isFav = focused?.let { favKey("live", accountId, it.id) in favs } ?: false,
            onPlay = { playAt(list.indexOf(focused)) },
            onGuide = { if (list.isNotEmpty()) guide = true },
            onToggleFav = { focused?.let { store.toggleFavorite(favKey("live", accountId, it.id)) } },
            modifier = Modifier
                .weight(0.38f)
                .fillMaxHeight(),
        )
    }
}

/** Kanalın şu anki programı (önbellekteyse hemen, değilse kısa bir beklemeden sonra yüklenir). */
@Composable
private fun rememberNowProgram(channel: LiveChannel, now: Long): EpgItem? {
    val epg by produceState(Graph.repo.peekShortEpg(channel.id), channel.id) {
        if (value == null) {
            delay(250)
            value = runCatching { Graph.repo.shortEpg(channel) }.getOrDefault(emptyList())
        }
    }
    return epg?.firstOrNull { it.start <= now && it.end > now }
}

@Composable
private fun ChannelRow(
    channel: LiveChannel,
    isFav: Boolean,
    moving: Boolean,
    modifier: Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val now by rememberNow()
    val program = rememberNowProgram(channel, now)
    FocusCard(
        onClick = onClick,
        onLongClick = onLongClick,
        onFocused = onFocus,
        modifier = modifier
            .fillMaxWidth()
            .height(62.dp)
            .then(if (moving) Modifier.border(2.dp, Gold, RoundedCornerShape(12.dp)) else Modifier),
        color = Color(0xFF121826),
        focusedColor = if (moving) Color(0xFF3A3220) else FocusBlue,
        shape = RoundedCornerShape(12.dp),
        focusScale = 1.02f,
    ) { focused ->
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                channel.num.toString(),
                color = if (focused) Color.White else Muted,
                fontSize = 13.sp,
                modifier = Modifier.width(34.dp),
                maxLines = 1,
            )
            ChannelLogo(channel, 42)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        channel.name,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isFav) Text("  ★", color = Gold, fontSize = 13.sp)
                }
                Text(
                    program?.title ?: if (channel.archive) "Arşivli kanal" else " ",
                    color = if (focused) Color.White else Muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (program != null) {
                    Spacer(Modifier.height(4.dp))
                    ProgressLine(progressOf(program, now), if (focused) Color.White else Accent, 3)
                }
            }
        }
    }
}

@Composable
fun ChannelLogo(channel: LiveChannel, sizeDp: Int) {
    Box(
        Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0x22FFFFFF)),
        contentAlignment = Alignment.Center,
    ) {
        if (channel.logo.isNullOrBlank()) {
            Text(channel.name.take(2).uppercase(), fontWeight = FontWeight.Bold, fontSize = (sizeDp / 3).sp)
        } else {
            AsyncImage(
                model = channel.logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp),
            )
        }
    }
}

@Composable
fun ProgressLine(fraction: Float, color: Color, heightDp: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .clip(RoundedCornerShape(50))
            .background(Color(0x24FFFFFF))
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(RoundedCornerShape(50))
                .background(color)
        )
    }
}

fun progressOf(item: EpgItem, now: Long): Float =
    ((now - item.start).toFloat() / (item.end - item.start).coerceAtLeast(1)).coerceIn(0f, 1f)

@Composable
private fun ChannelPanel(
    channel: LiveChannel?,
    isFav: Boolean,
    onPlay: () -> Unit,
    onGuide: () -> Unit,
    onToggleFav: () -> Unit,
    modifier: Modifier,
) {
    val now by rememberNow()
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Profil: ${Graph.store.activeProfile.name}", color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(formatTime(now), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        LivePreview(
            channel,
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        )
        Spacer(Modifier.height(10.dp))
        if (channel == null) {
            Text("Bir kanal seçin", color = Muted)
            return@Column
        }
        val epg by produceState(Graph.repo.peekShortEpg(channel.id), channel.id) {
            delay(300)
            value = runCatching { Graph.repo.shortEpg(channel) }.getOrDefault(emptyList())
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(channel.name, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(8.dp))
            Text("Kanal ${channel.num}", color = Muted, fontSize = 12.sp)
            if (channel.archive) {
                Spacer(Modifier.width(8.dp))
                ArchiveBadge("Arşiv")
            }
        }
        Spacer(Modifier.height(8.dp))
        val items = epg?.filter { it.end > now }
        val current = items?.firstOrNull { it.start <= now }
        when {
            items == null -> Text("Yayın akışı yükleniyor…", color = Muted, fontSize = 13.sp)
            current == null && items.isEmpty() -> Text("Yayın akışı bilgisi yok.", color = Muted, fontSize = 13.sp)
            else -> {
                if (current != null) NowCard(current, now)
                Spacer(Modifier.height(8.dp))
                items.filter { it !== current }.take(2).forEach {
                    Row(Modifier.padding(vertical = 2.dp)) {
                        Text(formatTime(it.start), color = Muted, fontSize = 13.sp, modifier = Modifier.width(52.dp))
                        Text(it.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        val multi = Graph.repo.multiViewAvailable
        val context = LocalContext.current
        Row(horizontalArrangement = Arrangement.spacedBy(if (multi) 8.dp else 10.dp)) {
            TvButton("▶ İzle", onClick = onPlay)
            TvButton("Yayın akışı", onClick = onGuide)
            if (multi) {
                TvButton("Çoklu") { context.startMultiView(listOf(channel.id), pickPane = 1) }
                TvButton(if (isFav) "★" else "☆", onClick = onToggleFav)
            } else {
                TvButton(if (isFav) "★" else "☆ Favori", onClick = onToggleFav)
            }
        }
    }
}

@Composable
private fun NowCard(item: EpgItem, now: Long) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Panel)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row {
            Text(
                "ŞİMDİ · ${formatTime(item.start)} – ${formatTime(item.end)}",
                color = Color(0xFF8FB8FF),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text("${((item.end - now) / 60_000).coerceAtLeast(0)} dk kaldı", color = Muted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(2.dp))
        Text(item.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        ProgressLine(progressOf(item, now), Accent, 4)
        if (item.description.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(item.description, color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
        }
    }
}

@Composable
fun ArchiveBadge(text: String) {
    Text(
        "↺ $text",
        color = Gold,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(Gold.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
