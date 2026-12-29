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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.AccountType
import com.kendi.iptvtv.data.LiveChannel
import com.kendi.iptvtv.data.Movie
import com.kendi.iptvtv.data.Series
import com.kendi.iptvtv.data.favKey
import com.kendi.iptvtv.player.play
import com.kendi.iptvtv.update.Updater
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val TR_LOCALE: Locale = Locale.forLanguageTag("tr")

@Composable
fun HomeScreen(nav: Nav) {
    val repo = Graph.repo
    val store = Graph.store
    val acc = repo.account
    val info = repo.userInfo
    val context = LocalContext.current
    val firstFocus = rememberInitialFocus()
    val now by rememberNow()

    // Ana sayfa her açıldığında (en fazla 30 dakikada bir) güncelleme denetle
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        Updater.checkIfDue(context, repo.http)
    }

    // "Açılışta son kanal": oturumun ilk ana sayfa açılışında son izlenen kanalı başlat
    LaunchedEffect(Unit) {
        if (Graph.autoStartDone) return@LaunchedEffect
        Graph.autoStartDone = true
        if (!store.autoStartLive) return@LaunchedEffect
        val accId = acc?.id ?: return@LaunchedEffect
        val lastId = store.recentLive.value.firstOrNull { it.startsWith("$accId|") }?.substringAfter('|')
            ?: return@LaunchedEffect
        val chs = runCatching { repo.liveChannels() }.getOrNull() ?: return@LaunchedEffect
        val idx = chs.indexOfFirst { it.id == lastId }
        if (idx >= 0) context.play(chs.map { it.toPlayItem() }, idx)
    }

    // Satırlar için listeler arka planda yüklenir (ilk açılışı yavaşlatmasın diye biraz bekleyerek)
    val live by produceState<List<LiveChannel>?>(null) {
        delay(300)
        value = runCatching { repo.liveChannels() }.getOrNull()
    }
    val movies by produceState<List<Movie>?>(repo.peekMovies()?.second) {
        if (value == null) {
            delay(900)
            value = runCatching { repo.movies() }.getOrNull()
        }
    }
    val series by produceState<List<Series>?>(repo.peekSeries()?.second) {
        if (value == null) {
            delay(1_500)
            value = runCatching { repo.series() }.getOrNull()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Ground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 40.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // ---------- Üst çubuk ----------
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(FocusBlue),
                contentAlignment = Alignment.Center,
            ) { Text("▶", fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("IPTV TV", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                val parts = mutableListOf(acc?.name.orEmpty())
                if (info != null) {
                    val exp = info.expDate
                    parts += if (exp == null) "Süresiz" else {
                        val days = ((exp - now) / 86_400_000L).coerceAtLeast(0)
                        "$days gün kaldı"
                    }
                    val a = info.activeConnections
                    val m = info.maxConnections
                    if (a != null && m != null) parts += "Bağlantı $a/$m"
                } else if (acc?.type == AccountType.M3U) {
                    parts += "M3U listesi"
                }
                Text(parts.filter { it.isNotBlank() }.joinToString(" · "), fontSize = 12.sp, color = Muted, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                Text(formatTime(now), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(
                    SimpleDateFormat("d MMMM, EEEE", TR_LOCALE).format(Date(now)).uppercase(TR_LOCALE),
                    fontSize = 11.sp,
                    color = Color(0xFF8FB8FF),
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp,
                )
            }
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChipButton(onClick = { nav.replaceAll(Screen.Profiles) }) {
                    ProfileAvatar(store.activeProfile, 26.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(store.activeProfile.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                ChipButton(onClick = { nav.replaceAll(Screen.Accounts) }) {
                    Text("Hesaplar", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                ChipButton(onClick = { nav.push(Screen.Settings) }) {
                    Text("Ayarlar", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        UpdatePanel(showAll = false)

        // ---------- Büyük kutular ----------
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            BigTile(
                "CANLI TV", live?.let { "${it.size} kanal" }.orEmpty(), Color(0xFF1D4ED8), "▣",
                Modifier
                    .weight(1f)
                    .focusRequester(firstFocus),
            ) { nav.push(Screen.LiveTv) }
            BigTile("FİLMLER", movies?.let { "${it.size} film" }.orEmpty(), Color(0xFF9F1D4F), "◧", Modifier.weight(1f)) {
                nav.push(Screen.Movies)
            }
            BigTile("DİZİLER", series?.let { "${it.size} dizi" }.orEmpty(), Color(0xFFA35A0B), "▤", Modifier.weight(1f)) {
                nav.push(Screen.SeriesList)
            }
            BigTile("YAYIN AKIŞI", "Bugün", Color(0xFF1F3A5F), "☰", Modifier.weight(1f)) {
                nav.push(Screen.LiveGuide)
            }
        }

        // ---------- İzlemeye devam et ----------
        ContinueWatchingRow()

        // ---------- Şimdi canlıda ----------
        live?.let { LiveNowRow(it) }

        // ---------- Yeni eklenenler ----------
        movies?.let { list ->
            val newest = remember(list) { list.sortedByDescending { it.added }.take(20) }
            if (newest.isNotEmpty()) {
                PosterRow("Yeni eklenen filmler", newest, { it.id }, { it.name }, { it.poster }, { it.rating }) {
                    nav.push(Screen.MovieDetail(it))
                }
            }
        }
        series?.let { list ->
            val newest = remember(list) { list.sortedByDescending { it.added }.take(20) }
            if (newest.isNotEmpty()) {
                PosterRow("Yeni eklenen diziler", newest, { it.id }, { it.name }, { it.cover }, { it.rating }) {
                    nav.push(Screen.SeriesDetail(it))
                }
            }
        }
    }
}

@Composable
private fun ChipButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    FocusCard(
        onClick = onClick,
        color = Panel,
        focusedColor = FocusBlue,
        shape = RoundedCornerShape(50),
        focusScale = 1.05f,
    ) { _ ->
        Row(
            Modifier.padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(6.dp))
            content()
        }
    }
}

@Composable
private fun BigTile(title: String, count: String, color: Color, glyph: String, modifier: Modifier, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = modifier.height(104.dp),
        color = color,
        focusedColor = color,
        shape = RoundedCornerShape(16.dp),
        focusScale = 1.05f,
    ) { _ ->
        Box(
            Modifier
                .size(110.dp)
                .align(Alignment.BottomEnd)
                .offset(x = 18.dp, y = 22.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
        )
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) { Text(glyph, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f), maxLines = 1)
                Text(count, fontSize = 11.sp, color = Color.White.copy(alpha = 0.8f), maxLines = 1)
            }
        }
    }
}

/** Favori kanallar (yoksa son izlenenler) ve şu an yayındaki programları. */
@Composable
private fun LiveNowRow(channels: List<LiveChannel>) {
    val context = LocalContext.current
    val store = Graph.store
    val accountId = Graph.repo.account?.id.orEmpty()
    val favs by store.favorites.collectAsState()
    val order by store.favoriteOrder.collectAsState()
    val recents by store.recentLive.collectAsState()
    val byId = remember(channels) { channels.associateBy { it.id } }
    val favList = remember(channels, favs, order) {
        val pos = order.withIndex().associate { it.value to it.index }
        channels.filter { favKey("live", accountId, it.id) in favs }
            .sortedBy { pos[favKey("live", accountId, it.id)] ?: Int.MAX_VALUE }
    }
    val recentList = remember(recents, byId) {
        recents.mapNotNull { k -> if (k.substringBefore('|') == accountId) byId[k.substringAfter('|')] else null }
    }
    val (title, list) = if (favList.isNotEmpty()) "Şimdi canlıda · favori kanallar" to favList
    else "Son izlenen kanallar" to recentList
    if (list.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title, bar = LiveRed)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 2.dp)) {
            itemsIndexed(list.take(12)) { index, ch ->
                val nowMs by rememberNow()
                val epg by produceState(Graph.repo.peekShortEpg(ch.id), ch.id) {
                    if (value == null) {
                        delay(200L + index * 120L)
                        value = runCatching { Graph.repo.shortEpg(ch) }.getOrDefault(emptyList())
                    }
                }
                val program = epg?.firstOrNull { it.start <= nowMs && it.end > nowMs }
                FocusCard(
                    onClick = { context.play(list.map { it.toPlayItem() }, index) },
                    modifier = Modifier
                        .width(330.dp)
                        .height(76.dp),
                    color = Color(0xFF121826),
                    focusedColor = FocusBlue,
                    shape = RoundedCornerShape(14.dp),
                    focusScale = 1.04f,
                ) { focused ->
                    Row(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChannelLogo(ch, 46)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(ch.name, fontSize = 12.sp, color = if (focused) Color.White else Color(0xFF8FB8FF), fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text(
                                program?.title ?: "Canlı yayın",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (program != null) {
                                Spacer(Modifier.height(4.dp))
                                ProgressLine(progressOf(program, nowMs), if (focused) Color.White else Accent, 3)
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "CANLI",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(LiveRed)
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> PosterRow(
    title: String,
    items: List<T>,
    idOf: (T) -> String,
    nameOf: (T) -> String,
    imageOf: (T) -> String?,
    ratingOf: (T) -> String?,
    onOpen: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title, bar = Gold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)) {
            itemsIndexed(items) { _, item ->
                FocusCard(
                    onClick = { onOpen(item) },
                    modifier = Modifier.width(124.dp),
                    color = Color.Transparent,
                    focusedColor = Color.Transparent,
                    focusScale = 1.08f,
                ) { focused ->
                    Column {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(10.dp))
                        ) {
                            ArtImage(imageOf(item), nameOf(item), Modifier.fillMaxSize(), fallbackColor(nameOf(item)))
                            Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { RatingBadge(ratingOf(item)) }
                        }
                        Text(
                            nameOf(item),
                            fontSize = 12.sp,
                            color = if (focused) Color.White else Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
                        )
                    }
                }
            }
        }
    }
}
