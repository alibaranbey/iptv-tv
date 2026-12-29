package com.kendi.iptvtv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.EpgItem
import com.kendi.iptvtv.ui.Accent
import com.kendi.iptvtv.ui.FocusBlue
import com.kendi.iptvtv.ui.FocusCard
import com.kendi.iptvtv.ui.Gold
import com.kendi.iptvtv.ui.LiveRed
import com.kendi.iptvtv.ui.Muted
import com.kendi.iptvtv.ui.Panel
import com.kendi.iptvtv.ui.PanelLight
import com.kendi.iptvtv.ui.ProgressLine
import com.kendi.iptvtv.ui.formatTime
import com.kendi.iptvtv.ui.progressOf
import com.kendi.iptvtv.ui.rememberNow
import kotlinx.coroutines.delay

// ---------------- Durum ----------------

class PlayerUiState {
    var panel by mutableStateOf<OverlayPanel>(OverlayPanel.None)
    var liveBar by mutableStateOf<LiveBarInfo?>(null)
    var liveBarVisible by mutableStateOf(false)
    var digits by mutableStateOf("")
    var reminder by mutableStateOf<com.kendi.iptvtv.data.Reminder?>(null)
    var controls by mutableStateOf<ControlsInfo?>(null)
}

/** Dizi/film oynatıcı kontrollerinin anlık bilgisi. */
data class ControlsInfo(
    val title: String,
    val subtitle: String?,
    val positionMs: Long,
    val durationMs: Long,
    val bufferedMs: Long,
    val playing: Boolean,
    val chips: List<String>,
    val endsAt: String?,
    val hasPrev: Boolean,
    val hasNext: Boolean,
    val cards: List<ControlCard>,
)

data class ControlCard(val id: String, val glyph: String, val title: String, val value: String)

sealed interface OverlayPanel {
    data object None : OverlayPanel
    data class Channels(val items: List<PlayItem>, val current: Int, val multiView: Boolean = false, val title: String = "KANAL LİSTESİ") : OverlayPanel
    data class Controls(val focusCards: Boolean) : OverlayPanel
    data class Tracks(val data: TrackMenuData) : OverlayPanel
    data class Error(val data: ErrorInfo) : OverlayPanel
}

data class LiveBarInfo(
    val num: String,
    val name: String,
    val logo: String?,
    val quality: String?,
    val now: EpgItem?,
    val next: List<EpgItem>,
    val archive: Boolean,
)

data class TrackChoice(val title: String, val sub: String, val selected: Boolean, val onSelect: () -> Unit)

data class TrackMenuData(
    val header: String,
    val audio: List<TrackChoice>,
    val subs: List<TrackChoice>,
    val size: String,
    val onSize: (String) -> Unit,
    val rememberOn: Boolean?,          // null: bu içerikte "dizide hatırla" yok
    val onRemember: (Boolean) -> Unit,
    val actions: List<Pair<String, () -> Unit>>,
    val sleepMinutes: Int,
    val sleepLeftMin: Int?,
    val onSleep: (Int) -> Unit,
)

data class ErrorInfo(
    val title: String,
    val message: String,
    val attempts: Int,
    val positionMs: Long,
    val durationMs: Long,
    val tech: String,
    val autoRetry: Boolean,
    val isLive: Boolean,
    val itemTitle: String,
    val itemSubtitle: String?,
)

interface OverlayCallbacks {
    fun onChannelPick(index: Int)
    fun onChannelLongPick(index: Int)
    fun onRetry()
    fun onOpenVlc()
    fun onClose()
    fun onPlayPause() {}
    fun onSeekBy(deltaMs: Long) {}
    fun onPrevItem() {}
    fun onNextItem() {}
    fun onControlCard(id: String) {}
}

// ---------------- Kök ----------------

@Composable
fun PlayerOverlay(ui: PlayerUiState, cb: OverlayCallbacks) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Accent)) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Box(Modifier.fillMaxSize()) {
                val panel = ui.panel
                val channelsOpen = panel is OverlayPanel.Channels
                val bar = ui.liveBar
                if (bar != null && (ui.liveBarVisible || channelsOpen) &&
                    panel !is OverlayPanel.Tracks && panel !is OverlayPanel.Error
                ) {
                    LiveBar(
                        bar,
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = if (channelsOpen) 316.dp else 28.dp, end = 28.dp, bottom = 24.dp),
                    )
                }
                if (ui.digits.isNotEmpty()) {
                    Column(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 24.dp, end = 28.dp),
                        horizontalAlignment = Alignment.End,
                    ) {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xCC080B12))
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Text(ui.digits, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                            Text("_", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Accent)
                        }
                    }
                }
                val rem = ui.reminder
                if (rem != null && panel is OverlayPanel.None) {
                    com.kendi.iptvtv.ui.ReminderCard(
                        rem,
                        System.currentTimeMillis(),
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 24.dp, end = 28.dp),
                    ) {
                        Text("OK  Kanala geç      Geri  Kapat", color = Color(0xFFC7CFDB), fontSize = 12.sp)
                    }
                }
                when (panel) {
                    is OverlayPanel.Channels -> ChannelListPanel(panel, cb, Modifier.align(Alignment.CenterStart))
                    is OverlayPanel.Tracks -> TrackPanel(panel.data, Modifier.align(Alignment.CenterEnd))
                    is OverlayPanel.Error -> ErrorPanel(panel.data, cb)
                    is OverlayPanel.Controls -> ui.controls?.let { VodControls(it, panel.focusCards, cb) }
                    OverlayPanel.None -> Unit
                }
            }
        }
    }
}

// ---------------- Canlı bilgi çubuğu ----------------

@Composable
private fun LiveBar(info: LiveBarInfo, modifier: Modifier) {
    val now by rememberNow()
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xE6080B12))
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(info.num, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Muted, modifier = Modifier.width(46.dp), maxLines = 1)
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x22FFFFFF)),
                contentAlignment = Alignment.Center,
            ) {
                if (info.logo.isNullOrBlank()) {
                    Text(info.name.take(2).uppercase(), fontWeight = FontWeight.Bold)
                } else {
                    AsyncImage(info.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(3.dp))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        info.now?.title ?: info.name,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "CANLI",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(LiveRed)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                Text(
                    listOfNotNull(info.name.takeIf { info.now != null }, info.quality).joinToString(" · ").ifBlank { " " },
                    color = Muted,
                    fontSize = 13.sp,
                    maxLines = 1,
                )
            }
            Text(formatTime(now), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        }
        val cur = info.now
        if (cur != null) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime(cur.start), color = Muted, fontSize = 12.sp)
                Spacer(Modifier.width(10.dp))
                ProgressLine(progressOf(cur, now), Accent, 5, Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Text(formatTime(cur.end), color = Muted, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (info.next.isNotEmpty()) {
                Text("SONRA", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(12.dp))
                info.next.take(2).forEachIndexed { i, n ->
                    if (i > 0) Text("   |   ", color = Color(0xFF4A5468), fontSize = 13.sp)
                    Text(
                        "${formatTime(n.start)}  ${n.title}",
                        fontSize = 13.sp,
                        color = if (i == 0) Color.White else Color(0xFFC7CFDB),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            } else {
                Text("OK  Kanal listesi      OK basılı  Ses, altyazı, uyku      ▲ ▼  Kanal      0-9  Numara", color = Muted, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
            if (info.archive && cur != null) {
                Text("↺ ◀ baştan izle (arşiv)", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ---------------- Hızlı kanal listesi ----------------

@Composable
private fun ChannelListPanel(panel: OverlayPanel.Channels, cb: OverlayCallbacks, modifier: Modifier) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (panel.current - 4).coerceAtLeast(0))
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { fr.requestFocus() }
    }
    Column(
        modifier
            .width(296.dp)
            .fillMaxHeight()
            .background(Color(0xE6080B12))
            .padding(horizontal = 12.dp, vertical = 18.dp)
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            Text(panel.title, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("${panel.items.size} " + if (panel.title == "BÖLÜMLER") "bölüm" else "kanal", color = Muted, fontSize = 12.sp)
        }
        if (panel.multiView) {
            Text(
                "OK basılı tut: yanına ekleyip çoklu izle",
                color = Gold,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(2.dp),
        ) {
            itemsIndexed(panel.items) { index, item ->
                val isCurrent = index == panel.current
                val epg by produceState(item.channelId?.let { Graph.repo.peekShortEpg(it) }, item.channelId) {
                    val ch = item.channelId?.let { Graph.repo.cachedChannel(it) } ?: return@produceState
                    if (value == null) {
                        delay(200)
                        value = runCatching { Graph.repo.shortEpg(ch) }.getOrDefault(emptyList())
                    }
                }
                val nowMs = System.currentTimeMillis()
                val program = epg?.firstOrNull { it.start <= nowMs && it.end > nowMs }
                FocusCard(
                    onClick = { cb.onChannelPick(index) },
                    onLongClick = if (panel.multiView) ({ cb.onChannelLongPick(index) }) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .then(if (isCurrent) Modifier.focusRequester(fr) else Modifier),
                    color = if (isCurrent) Color(0x14FFFFFF) else Color.Transparent,
                    focusedColor = FocusBlue,
                    focusScale = 1.02f,
                ) { focused ->
                    Row(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(item.subtitle.orEmpty(), color = if (focused) Color.White else Muted, fontSize = 12.sp, modifier = Modifier.width(if (panel.title == "BÖLÜMLER") 52.dp else 30.dp), maxLines = 1)
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0x22FFFFFF)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (item.logo.isNullOrBlank()) {
                                Text(item.title.take(2).uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            } else {
                                AsyncImage(item.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(2.dp))
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (program != null) {
                                Text(program.title, fontSize = 11.sp, color = if (focused) Color.White else Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (isCurrent) {
                            Text("● İZLENİYOR", color = if (focused) Color.White else LiveRed, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Ses ve altyazı ----------------

@Composable
private fun TrackPanel(data: TrackMenuData, modifier: Modifier) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { fr.requestFocus() }
    }
    val firstAudio = data.audio.indexOfFirst { it.selected }.takeIf { it >= 0 } ?: 0
    val focusOnSubs = data.audio.isEmpty()
    val firstSub = data.subs.indexOfFirst { it.selected }.takeIf { it >= 0 } ?: 0

    Column(
        modifier
            .width(500.dp)
            .fillMaxHeight()
            .background(Color(0xF00B0F17))
            .padding(horizontal = 24.dp, vertical = 22.dp)
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Ses ve altyazı", fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(data.header, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(220.dp))
        }
        if (data.actions.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                data.actions.forEach { (label, action) -> SmallChip(label, selected = false, onClick = action) }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TrackColumn("SES", data.audio, "Bu içerikte ses seçeneği yok", if (!focusOnSubs) firstAudio else -1, fr, Modifier.weight(1f))
            TrackColumn("ALTYAZI", data.subs, "Bu içerikte altyazı yok", if (focusOnSubs) firstSub else -1, fr, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Text("ALTYAZI BOYUTU", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("s" to "Küçük", "m" to "Orta", "l" to "Büyük", "xl" to "Çok büyük").forEach { (k, label) ->
                SmallChip(label, selected = data.size == k, modifier = Modifier.weight(1f)) { data.onSize(k) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "UYKU ZAMANLAYICISI" + (data.sleepLeftMin?.let { "  ·  $it dk sonra kapanacak" } ?: ""),
            color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "Kapalı", 30 to "30 dk", 60 to "60 dk", 90 to "90 dk", 120 to "120 dk").forEach { (m, label) ->
                SmallChip(label, selected = data.sleepMinutes == m, modifier = Modifier.weight(1f)) { data.onSleep(m) }
            }
        }
        val rem = data.rememberOn
        if (rem != null) {
            Spacer(Modifier.height(12.dp))
            FocusCard(
                onClick = { data.onRemember(!rem) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                color = Panel,
                focusedColor = FocusBlue,
                focusScale = 1.02f,
            ) { _ ->
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Bu dizide hep bu seçimi kullan", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("Sonraki bölümler aynı ses ve altyazıyla açılır", fontSize = 11.sp, color = Color(0xFFC7CFDB))
                    }
                    Box(
                        Modifier
                            .size(width = 42.dp, height = 24.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (rem) Accent else Color(0xFF4A5468)),
                        contentAlignment = if (rem) Alignment.CenterEnd else Alignment.CenterStart,
                    ) {
                        Box(
                            Modifier
                                .padding(3.dp)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("▲ ▼  Seç      ◀ ▶  Sütun değiştir      Geri  Kapat", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun TrackColumn(
    title: String,
    choices: List<TrackChoice>,
    emptyText: String,
    focusIndex: Int,
    fr: FocusRequester,
    modifier: Modifier,
) {
    Column(modifier.fillMaxHeight()) {
        Text(title, color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        if (choices.isEmpty()) {
            Text(emptyText, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(4.dp))
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(2.dp),
            state = rememberLazyListState(initialFirstVisibleItemIndex = (focusIndex - 2).coerceAtLeast(0)),
        ) {
            itemsIndexed(choices) { i, c ->
                FocusCard(
                    onClick = c.onSelect,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .then(if (i == focusIndex) Modifier.focusRequester(fr) else Modifier),
                    color = if (c.selected) Color(0xFF1E2A44) else Panel,
                    focusedColor = FocusBlue,
                    focusScale = 1.02f,
                    shape = RoundedCornerShape(11.dp),
                ) { focused ->
                    Row(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(if (c.selected) Color.White else Color.Transparent)
                                .border(2.dp, if (c.selected) Color.White else Color(0xFF5A6478), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (c.selected) Text("✓", color = Color(0xFF0B0F17), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(c.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (c.sub.isNotBlank()) {
                                Text(c.sub, fontSize = 11.sp, color = if (focused) Color.White else Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        color = PanelLight,
        focusedColor = FocusBlue,
        selected = selected,
        selectedColor = Color.White,
        focusScale = 1.04f,
    ) { focused ->
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected && !focused) Color(0xFF0B0F17) else Color.White,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 14.dp),
        )
    }
}

// ---------------- Hata ekranı ----------------

@Composable
private fun ErrorPanel(data: ErrorInfo, cb: OverlayCallbacks) {
    val fr = remember { FocusRequester() }
    var left by remember(data) { mutableIntStateOf(10) }
    var cancelled by remember(data) { mutableStateOf(false) }
    LaunchedEffect(data) {
        delay(80)
        runCatching { fr.requestFocus() }
    }
    LaunchedEffect(data, cancelled) {
        if (!data.autoRetry || cancelled) return@LaunchedEffect
        while (left > 0) {
            delay(1_000)
            left--
        }
        cb.onRetry()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xC0060810))
    ) {
        Column(Modifier.padding(start = 36.dp, top = 28.dp)) {
            Text(data.itemTitle, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            data.itemSubtitle?.let { Text(it, color = Muted, fontSize = 13.sp, maxLines = 1) }
        }
        Column(
            Modifier
                .align(Alignment.Center)
                .width(500.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Panel)
                .padding(horizontal = 28.dp, vertical = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Gold.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("!", color = Gold, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(data.title, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    if (data.attempts > 0) {
                        Text("${data.attempts} kez yeniden bağlanmayı denedik, olmadı.", color = Muted, fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(data.message, color = Color(0xFFC7CFDB), fontSize = 14.sp, lineHeight = 20.sp)
            if (!data.isLive && data.positionMs > 0) {
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0F1420))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Kaldığın yer", color = Muted, fontSize = 12.sp)
                    Spacer(Modifier.width(8.dp))
                    Text(formatClock(data.positionMs), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (data.durationMs > 0) {
                        Spacer(Modifier.width(10.dp))
                        ProgressLine(data.positionMs.toFloat() / data.durationMs, Accent, 4, Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        Text(formatClock(data.durationMs), color = Muted, fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ErrorButton(
                    if (!data.isLive && data.positionMs > 0) "↻  Kaldığım yerden dene" else "↻  Tekrar dene",
                    primary = true,
                    modifier = Modifier.focusRequester(fr),
                    onFocused = {},
                    onClick = cb::onRetry,
                )
                ErrorButton("VLC'de aç", primary = false, onFocused = { cancelled = true }, onClick = cb::onOpenVlc)
                ErrorButton("Kapat", primary = false, onFocused = { cancelled = true }, onClick = cb::onClose)
            }
            Spacer(Modifier.height(12.dp))
            if (data.autoRetry && !cancelled) {
                Text("$left sn sonra otomatik tekrar denenecek", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
            }
            Text(
                data.tech,
                color = Color(0xFF7D879A),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF0F1420))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun ErrorButton(
    text: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    FocusCard(
        onClick = onClick,
        onFocused = onFocused,
        modifier = modifier.height(46.dp),
        color = if (primary) Color(0xFF1E3A70) else PanelLight,
        focusedColor = FocusBlue,
        focusScale = 1.05f,
    ) { _ ->
        Text(
            text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 18.dp),
        )
    }
}

private fun formatClock(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

// ---------------- Dizi/film kontrolleri ----------------

@Composable
private fun VodControls(info: ControlsInfo, focusCards: Boolean, cb: OverlayCallbacks) {
    val playFr = remember { FocusRequester() }
    val cardFr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        runCatching { (if (focusCards) cardFr else playFr).requestFocus() }
    }
    val now by rememberNow()
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(130.dp)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xCC05070C), Color.Transparent)))
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.62f)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color(0xD905070C), 1f to Color(0xF505070C)))
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 36.dp, vertical = 22.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(info.title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                info.subtitle?.let { Text(it, fontSize = 13.sp, color = Color(0xFFC7CFDB), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(formatTime(now), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                info.endsAt?.let { Text("Bitiş $it", fontSize = 12.sp, color = Color(0xFFC7CFDB)) }
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 36.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatClock(info.positionMs), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(64.dp))
                SeekBar(info, cb, Modifier.weight(1f))
                Text(
                    if (info.durationMs > 0) formatClock(info.durationMs) else "--:--",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.width(64.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    info.chips.forEach { c ->
                        Text(
                            c,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier
                                .border(1.dp, Color(0x59FFFFFF), RoundedCornerShape(5.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (info.hasPrev || info.hasNext) RoundButton("|◀", 40, enabled = info.hasPrev) { cb.onPrevItem() }
                    RoundButton("−10", 40) { cb.onSeekBy(-10_000) }
                    RoundButton(if (info.playing) "❚❚" else "▶", 54, primary = true, modifier = Modifier.focusRequester(playFr)) { cb.onPlayPause() }
                    RoundButton("+10", 40) { cb.onSeekBy(10_000) }
                    if (info.hasPrev || info.hasNext) RoundButton("▶|", 40, enabled = info.hasNext) { cb.onNextItem() }
                }
                Spacer(Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                info.cards.forEachIndexed { i, c ->
                    FocusCard(
                        onClick = { cb.onControlCard(c.id) },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .then(if (i == 0) Modifier.focusRequester(cardFr) else Modifier),
                        color = Color(0xE61E2638),
                        focusedColor = Color.White,
                        shape = RoundedCornerShape(12.dp),
                        focusScale = 1.05f,
                    ) { focused ->
                        Row(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(26.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (focused) FocusBlue else Color(0x1AFFFFFF)),
                                contentAlignment = Alignment.Center,
                            ) { Text(c.glyph, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color.White) }
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(c.title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (focused) Color(0xFF0B0F17) else Color.White, maxLines = 1)
                                Text(c.value, fontSize = 10.sp, color = if (focused) Color(0xFF3B4558) else Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundButton(
    label: String,
    sizeDp: Int,
    primary: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    FocusCard(
        onClick = { if (enabled) onClick() },
        modifier = modifier.size(sizeDp.dp),
        color = if (primary) Color.White else Color(0x1FFFFFFF),
        focusedColor = if (primary) Color.White else FocusBlue,
        shape = CircleShape,
        focusScale = 1.12f,
    ) { focused ->
        Text(
            label,
            fontSize = if (primary) 18.sp else 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = when {
                !enabled -> Color(0x66FFFFFF)
                primary -> Color(0xFF0B0F17)
                else -> Color.White
            },
            modifier = Modifier.align(Alignment.Center),
        )
        if (primary && focused) {
            Box(
                Modifier
                    .fillMaxSize()
                    .border(3.dp, Accent, CircleShape)
            )
        }
    }
}

/** Kumandayla ◀ ▶ basınca saran ilerleme çubuğu. */
@Composable
private fun SeekBar(info: ControlsInfo, cb: OverlayCallbacks, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    val dur = info.durationMs.coerceAtLeast(1)
    val played = (info.positionMs.toFloat() / dur).coerceIn(0f, 1f)
    val buffered = (info.bufferedMs.toFloat() / dur).coerceIn(0f, 1f)
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier
            .height(26.dp)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val step = if (e.nativeKeyEvent.repeatCount > 0) 30_000L else 10_000L
                when (e.key) {
                    Key.DirectionLeft -> { cb.onSeekBy(-step); true }
                    Key.DirectionRight -> { cb.onSeekBy(step); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { cb.onPlayPause(); true }
                    else -> false
                }
            }
            .focusable(),
        contentAlignment = Alignment.CenterStart,
    ) {
        val barH = if (focused) 8.dp else 5.dp
        Box(
            Modifier
                .fillMaxWidth()
                .height(barH)
                .clip(RoundedCornerShape(50))
                .background(Color(0x38FFFFFF))
        ) {
            Box(Modifier.fillMaxWidth(buffered).fillMaxHeight().background(Color(0x66FFFFFF)))
            Box(Modifier.fillMaxWidth(played).fillMaxHeight().background(Accent))
        }
        val thumb = if (focused) 18.dp else 12.dp
        Box(
            Modifier
                .padding(start = (maxWidth - thumb) * played)
                .size(thumb)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}
