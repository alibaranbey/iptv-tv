package com.kendi.iptvtv.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.Reminder
import com.kendi.iptvtv.player.play
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Gösterilmesi gereken hatırlatma: başlamasına 1 dakika kala ya da başlamış ama bitmemiş. */
fun dueReminder(now: Long = System.currentTimeMillis()): Reminder? {
    val acc = Graph.repo.account?.id ?: return null
    return Graph.store.reminders.value.firstOrNull { it.accountId == acc && now >= it.start - 60_000 && now < it.end }
}

/** Hatırlatılan kanalı, kanal listesiyle birlikte (kanal değiştirilebilsin diye) açar. */
suspend fun Context.openReminderChannel(r: Reminder) {
    Graph.store.removeReminder(r.key)
    val chs = runCatching { Graph.repo.liveChannels() }.getOrDefault(emptyList())
    val idx = chs.indexOfFirst { it.id == r.channelId }
    if (idx < 0) {
        Toast.makeText(this, "${r.channelName} listede bulunamadı", Toast.LENGTH_LONG).show()
        return
    }
    play(chs.map { it.toPlayItem() }, idx)
}

/** Uygulama menülerindeyken hatırlatma kartı; program başlayınca (ayar açıksa) kanalı kendisi açar. */
@Composable
fun ReminderHost(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val reminders by Graph.store.reminders.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            now = System.currentTimeMillis()
        }
    }
    val r = remember(reminders, now) { dueReminder(now) } ?: return
    if (!lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) return

    val started = now >= r.start
    LaunchedEffect(r.key, started) {
        if (started && Graph.store.reminderAutoSwitch) context.openReminderChannel(r)
    }
    val fr = remember { FocusRequester() }
    LaunchedEffect(r.key) {
        delay(120)
        runCatching { fr.requestFocus() }
    }
    ReminderCard(r, now, modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvButton("Kanala geç", modifier = Modifier.focusRequester(fr)) {
                scope.launch { context.openReminderChannel(r) }
            }
            TvButton("Kapat") { Graph.store.removeReminder(r.key) }
        }
    }
}

@Composable
fun ReminderCard(r: Reminder, now: Long, modifier: Modifier = Modifier, actions: @Composable () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .width(340.dp)
            .clip(shape)
            .background(Color(0xF2161C28))
            .border(1.dp, Gold.copy(alpha = 0.5f), shape)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("●", color = Gold, fontSize = 11.sp)
            Spacer(Modifier.width(6.dp))
            Text("HATIRLATMA", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Spacer(Modifier.weight(1f))
            Text(
                if (now >= r.start) "Başladı · ${formatTime(r.start)}" else "${formatTime(r.start)}'de başlıyor",
                color = Muted,
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(r.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(r.channelName, color = Color(0xFFC7CFDB), fontSize = 13.sp, maxLines = 1)
        if (now < r.start && Graph.store.reminderAutoSwitch) {
            Text("Başlayınca kanala kendiliğinden geçilecek", color = Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(10.dp))
        actions()
    }
}
