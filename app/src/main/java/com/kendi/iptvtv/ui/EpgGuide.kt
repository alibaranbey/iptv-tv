package com.kendi.iptvtv.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.EpgItem
import com.kendi.iptvtv.data.LiveChannel
import com.kendi.iptvtv.data.Reminder
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val MIN = 60_000L
private const val HALF = 30 * MIN
private const val WINDOW = 4 * HALF          // ekranda 2 saat
private const val DAY = 24 * 60 * MIN
private val TR = Locale.forLanguageTag("tr")

/** Ekrandaki saatler yarım dakikada bir güncellensin diye. */
@Composable
fun rememberNow(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(30_000)
        value = System.currentTimeMillis()
    }
}

fun formatDayShort(ms: Long): String {
    val days = dayDiff(ms, System.currentTimeMillis())
    return when (days) {
        0 -> "Bugün"
        1 -> "Dün"
        -1 -> "Yarın"
        else -> SimpleDateFormat("d MMM EEE", TR).format(Date(ms))
    }
}

private fun startOfDay(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** Kaç gün önce (0 = bugün). */
private fun dayDiff(ms: Long, now: Long): Int = ((startOfDay(now) - startOfDay(ms) + DAY / 2) / DAY).toInt()

private fun alignHalf(ms: Long): Long {
    val tz = java.util.TimeZone.getDefault().getOffset(ms)
    return ((ms + tz) / HALF) * HALF - tz
}

/**
 * TiviMate tarzı yayın akışı rehberi: kanallar alt alta, saatler yan yana.
 * Izgara tek bir odak noktasıdır; kumanda tuşlarını kendisi yorumlar (TV'de hızlı ve öngörülebilir gezinme için).
 */
@Composable
fun EpgGuide(
    channels: List<LiveChannel>,
    startIndex: Int,
    onPlayLive: (Int) -> Unit,
    onPlayArchive: (LiveChannel, EpgItem) -> Unit,
    onSelectChannel: (LiveChannel) -> Unit,
) {
    val repo = Graph.repo
    val context = LocalContext.current
    val now by rememberNow()
    val scope = rememberCoroutineScope()

    if (channels.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Bu kategoride kanal yok.", color = Muted) }
        return
    }

    var selRow by rememberSaveable { mutableIntStateOf(startIndex.coerceIn(0, channels.lastIndex)) }
    var cursor by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var windowStart by rememberSaveable { mutableLongStateOf(alignHalf(System.currentTimeMillis()) - HALF) }
    val epg = remember { mutableStateMapOf<String, List<EpgItem>>() }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (selRow - 2).coerceAtLeast(0))
    val gridFocus = remember { FocusRequester() }
    var gridFocused by remember { mutableStateOf(false) }
    val reminders by Graph.store.reminders.collectAsState()
    val accountId = repo.account?.id.orEmpty()
    val reminderKeys = remember(reminders) { reminders.map { it.key }.toSet() }

    selRow = selRow.coerceIn(0, channels.lastIndex)
    val ch = channels[selRow]
    val items = epg[ch.id]
    val sel = items?.firstOrNull { cursor >= it.start && cursor < it.end }

    LaunchedEffect(ch.id) { onSelectChannel(ch) }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { gridFocus.requestFocus() }
    }

    fun ensureVisible(t: Long) {
        if (t < windowStart || t >= windowStart + WINDOW - HALF) windowStart = alignHalf(t) - HALF
    }

    fun moveRow(delta: Int) {
        val target = (selRow + delta).coerceIn(0, channels.lastIndex)
        if (target == selRow) return
        selRow = target
        val first = listState.firstVisibleItemIndex
        val visible = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(2)
        scope.launch {
            when {
                target < first -> listState.scrollToItem(target)
                target > first + visible - 2 -> listState.scrollToItem((target - visible + 2).coerceAtLeast(0))
            }
        }
    }

    fun moveTime(forward: Boolean) {
        val list = items.orEmpty()
        val minTime = now - 8 * DAY
        val maxTime = now + 7 * DAY
        cursor = if (forward) {
            val from = sel?.end ?: (cursor + 1)
            list.firstOrNull { it.start >= from }?.start ?: (alignHalf(cursor) + HALF)
        } else {
            val from = sel?.start ?: cursor
            list.lastOrNull { it.end <= from }?.start ?: (alignHalf(cursor - 1))
        }.coerceIn(minTime, maxTime)
        ensureVisible(cursor)
    }

    fun hasReminder(c: LiveChannel, item: EpgItem) = "$accountId|${c.id}|${item.start}" in reminderKeys

    fun toggleReminder(c: LiveChannel, item: EpgItem) {
        val key = "$accountId|${c.id}|${item.start}"
        if (key in reminderKeys) {
            Graph.store.removeReminder(key)
            Toast.makeText(context, "Hatırlatma kaldırıldı", Toast.LENGTH_SHORT).show()
        } else {
            Graph.store.addReminder(Reminder(accountId, c.id, c.name, item.title.ifBlank { c.name }, item.start, item.end))
            val how = if (Graph.store.reminderAutoSwitch) "başlayınca kanala geçilecek" else "başlamadan 1 dk önce uyarılacaksınız"
            Toast.makeText(context, "Hatırlatma kuruldu: ${formatDayShort(item.start)} ${formatTime(item.start)} · $how", Toast.LENGTH_LONG).show()
        }
    }

    fun activate() {
        val s = sel
        when {
            s == null -> onPlayLive(selRow)
            s.start <= now && s.end > now -> onPlayLive(selRow)
            s.end <= now -> if (repo.canCatchup(ch, s)) onPlayArchive(ch, s) else {
                Toast.makeText(context, "Bu program arşivde yok.", Toast.LENGTH_SHORT).show()
            }
            else -> toggleReminder(ch, s)
        }
    }

    val maxBackDays = (if (ch.archiveDays > 0) ch.archiveDays else if (ch.archive) 3 else 1).coerceAtMost(7)
    val dayOffset = dayDiff(cursor, now).coerceAtLeast(0)

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 18.dp)
    ) {
        // ---------- Seçili program ----------
        Row(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
        ) {
            LivePreview(
                ch,
                Modifier
                    .width(266.dp)
                    .fillMaxHeight(),
            )
            Spacer(Modifier.width(20.dp))
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${ch.num} · ${ch.name}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (sel != null) {
                        Text(
                            "   ${formatDayShort(sel.start)} ${formatTime(sel.start)} – ${formatTime(sel.end)}",
                            color = Muted,
                            fontSize = 13.sp,
                            maxLines = 1,
                        )
                    }
                    if (sel != null && sel.end <= now && repo.canCatchup(ch, sel)) {
                        Spacer(Modifier.width(10.dp))
                        ArchiveBadge("Arşivde")
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    sel?.title ?: if (items == null) "Yükleniyor…" else "Yayın akışı bilgisi yok",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    sel?.description.orEmpty(),
                    color = Color(0xFFC7CFDB),
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val isLiveNow = sel == null || (sel.start <= now && sel.end > now)
                    val canArchive = sel != null && repo.canCatchup(ch, sel)
                    val primary = when {
                        isLiveNow -> "● Canlı izle"
                        sel != null && sel.end <= now && canArchive -> "↺ Arşivden izle"
                        sel != null && sel.end <= now -> "Arşivde yok"
                        sel != null && hasReminder(ch, sel) -> "● Hatırlatmayı kaldır"
                        else -> "● Hatırlat"
                    }
                    TvButton(primary) { activate() }
                    if (isLiveNow && canArchive && sel != null) {
                        TvButton("↺ Baştan izle") { onPlayArchive(ch, sel) }
                    }
                    TvButton("Şimdi") {
                        cursor = System.currentTimeMillis()
                        ensureVisible(cursor)
                        runCatching { gridFocus.requestFocus() }
                    }
                    TvButton("Gün: ${formatDayShort(cursor)}") {
                        val next = if (dayOffset >= maxBackDays) 0 else dayOffset + 1
                        cursor = System.currentTimeMillis() - next * DAY
                        ensureVisible(cursor)
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // ---------- Izgara ----------
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0F1420))
                .then(if (gridFocused) Modifier else Modifier)
                .focusRequester(gridFocus)
                .onFocusChanged { gridFocused = it.isFocused }
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionRight -> { moveTime(true); true }
                        Key.DirectionLeft -> { moveTime(false); true }
                        Key.DirectionUp -> if (selRow == 0) false else { moveRow(-1); true }
                        Key.DirectionDown -> { moveRow(1); true }
                        Key.ChannelUp, Key.PageUp -> { moveRow(-6); true }
                        Key.ChannelDown, Key.PageDown -> { moveRow(6); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { activate(); true }
                        else -> false
                    }
                }
                .focusable()
        ) {
            val channelCol = 190.dp
            val timeline = maxWidth - channelCol
            val dpPerMs = timeline.value / WINDOW
            val windowEnd = windowStart + WINDOW
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                ) {
                    Box(
                        Modifier
                            .width(channelCol)
                            .fillMaxHeight()
                            .padding(start = 14.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            SimpleDateFormat("EEEE d MMMM", TR).format(Date(cursor)).replaceFirstChar { it.uppercase(TR) },
                            color = Muted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clipToBounds()
                    ) {
                        for (i in 0 until 4) {
                            val t = windowStart + i * HALF
                            Box(
                                Modifier
                                    .offset(x = ((t - windowStart) * dpPerMs).dp)
                                    .fillMaxHeight()
                                    .padding(start = 8.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text(formatTime(t), color = Muted, fontSize = 12.sp)
                            }
                        }
                        if (now in windowStart until windowEnd) {
                            Text(
                                formatTime(now),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .offset(x = ((now - windowStart) * dpPerMs).dp - 18.dp, y = 7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(LiveRed)
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                LazyColumn(state = listState, userScrollEnabled = false) {
                    itemsIndexed(channels, key = { _, c -> c.id }) { idx, c ->
                        GuideRow(
                            channel = c,
                            selected = idx == selRow,
                            selectedItem = if (idx == selRow) sel else null,
                            gridFocused = gridFocused,
                            epg = epg,
                            windowStart = windowStart,
                            dpPerMs = dpPerMs,
                            channelColDp = channelCol.value,
                            now = now,
                            reminderKeys = reminderKeys,
                            accountId = accountId,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            "◀ ▶  Zamanda gez     ▲ ▼  Kanal     OK  İzle / arşivden aç / hatırlat     ↺  Arşivde     ●  Hatırlatma kurulu     Geri  Kanal listesi",
            color = Muted,
            fontSize = 12.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun GuideRow(
    channel: LiveChannel,
    selected: Boolean,
    selectedItem: EpgItem?,
    gridFocused: Boolean,
    epg: SnapshotStateMap<String, List<EpgItem>>,
    windowStart: Long,
    dpPerMs: Float,
    channelColDp: Float,
    now: Long,
    reminderKeys: Set<String>,
    accountId: String,
) {
    val repo = Graph.repo
    LaunchedEffect(channel.id) {
        if (!epg.containsKey(channel.id)) {
            delay(120)
            epg[channel.id] = runCatching { repo.fullEpg(channel) }.getOrDefault(emptyList())
        }
    }
    val list = epg[channel.id]
    val windowEnd = windowStart + WINDOW
    val highlight = if (gridFocused) FocusBlue else Color(0xFF2B3550)

    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
    ) {
        Row(
            Modifier
                .width(channelColDp.dp)
                .fillMaxHeight()
                .background(if (selected) Panel else Color.Transparent)
                .padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(channel.num.toString(), color = Muted, fontSize = 12.sp, modifier = Modifier.width(30.dp), maxLines = 1)
            ChannelLogo(channel, 32)
            Spacer(Modifier.width(8.dp))
            Text(channel.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .clipToBounds()
        ) {
            if (now in windowStart until windowEnd) {
                Box(
                    Modifier
                        .offset(x = ((now - windowStart) * dpPerMs).dp)
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(LiveRed.copy(alpha = 0.8f))
                )
            }
            when {
                list == null -> Text("Yükleniyor…", color = Muted, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp))
                list.isEmpty() -> ProgramBox(
                    title = "Yayın akışı bilgisi yok",
                    time = "OK ile canlı izle",
                    archive = false,
                    xDp = 2f,
                    widthDp = WINDOW * dpPerMs - 4f,
                    bg = if (selected) highlight else Panel,
                    border = selected && gridFocused,
                )
                else -> list.forEach { item ->
                    if (item.end <= windowStart || item.start >= windowEnd) return@forEach
                    val s = maxOf(item.start, windowStart)
                    val e = minOf(item.end, windowEnd)
                    val isSel = selected && item == selectedItem
                    val live = item.start <= now && item.end > now
                    val past = item.end <= now
                    ProgramBox(
                        title = item.title,
                        time = "${formatTime(item.start)} – ${formatTime(item.end)}" + if (live) " · Şimdi" else "",
                        archive = past && repo.canCatchup(channel, item, now),
                        reminder = "$accountId|${channel.id}|${item.start}" in reminderKeys,
                        xDp = (s - windowStart) * dpPerMs + 2f,
                        widthDp = (e - s) * dpPerMs - 4f,
                        bg = when {
                            isSel -> highlight
                            live -> Color(0xFF1E2A44)
                            past -> Color(0xFF141A26)
                            else -> Panel
                        },
                        border = isSel && gridFocused,
                        dim = past && !isSel,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgramBox(
    title: String,
    time: String,
    archive: Boolean,
    xDp: Float,
    reminder: Boolean = false,
    widthDp: Float,
    bg: Color,
    border: Boolean,
    dim: Boolean = false,
) {
    if (widthDp <= 1f) return
    val shape = RoundedCornerShape(7.dp)
    Box(
        Modifier
            .offset(x = xDp.dp)
            .padding(vertical = 4.dp)
            .width(widthDp.dp)
            .fillMaxHeight()
            .clip(shape)
            .background(bg)
            .then(if (border) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        if (widthDp < 26f) return@Box
        Column(verticalArrangement = Arrangement.Center, modifier = Modifier.fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (archive) Text("↺ ", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                if (reminder) Text("● ", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    title,
                    color = if (dim) Color(0xFFC7CFDB) else Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(time, color = if (border) Color.White else Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Clip)
        }
    }
}
