package com.kendi.iptvtv.player

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.CAT_ALL
import com.kendi.iptvtv.data.CAT_FAV
import com.kendi.iptvtv.data.CAT_RECENT
import com.kendi.iptvtv.data.Category
import com.kendi.iptvtv.data.LiveChannel
import com.kendi.iptvtv.data.USER_AGENT
import com.kendi.iptvtv.data.favKey
import com.kendi.iptvtv.ui.Accent
import com.kendi.iptvtv.ui.FocusBlue
import com.kendi.iptvtv.ui.FocusCard
import com.kendi.iptvtv.ui.Gold
import com.kendi.iptvtv.ui.Muted
import com.kendi.iptvtv.ui.Panel
import com.kendi.iptvtv.ui.formatTime
import com.kendi.iptvtv.ui.rememberNow
import com.kendi.iptvtv.ui.toPlayItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Çoklu izlemeyi başlatır. [channelIds] bölmelere sırayla yerleşir; [pickPane] açılışta kanal seçilecek bölme. */
fun Context.startMultiView(channelIds: List<String>, pickPane: Int = -1) {
    startActivity(
        Intent(this, MultiViewActivity::class.java)
            .putStringArrayListExtra("channels", ArrayList(channelIds.take(4)))
            .putExtra("pickPane", pickPane)
    )
}

/**
 * 2'li / 4'lü çoklu izleme. Her bölme kendi oynatıcısıyla çalışır; ses yalnızca seçili bölmeden gelir.
 * Paketin bağlantı sınırından fazla bölme açılmaz.
 */
@OptIn(UnstableApi::class)
class MultiViewActivity : ComponentActivity() {

    private val handler = Handler(Looper.getMainLooper())

    private var layout by mutableIntStateOf(2)
    private val panes = mutableStateListOf<LiveChannel?>(null, null, null, null)
    private val players = mutableStateListOf<ExoPlayer?>(null, null, null, null)
    /** "" = oynuyor, "loading" = bağlanıyor, başka metin = hata açıklaması */
    private val paneState = mutableStateListOf("", "", "", "")
    private var active by mutableIntStateOf(0)
    private var pickerFor by mutableIntStateOf(-1)
    private var sheetOpen by mutableStateOf(false)
    private var hintsVisible by mutableStateOf(true)
    private var channels by mutableStateOf<List<LiveChannel>>(emptyList())
    private var categories by mutableStateOf<List<Category>>(emptyList())
    private var loaded = false
    private val retryCount = IntArray(4)
    private val maxStreams: Int get() = Graph.repo.maxStreams

    private val hideHints = Runnable { hintsVisible = false }
    private val sleepCheck = object : Runnable {
        override fun run() {
            val at = Graph.sleepAt
            if (at > 0 && System.currentTimeMillis() >= at) {
                Graph.sleepAt = 0
                Graph.sleepMinutes = 0
                releaseAll()
                finishAffinity()
                return
            }
            handler.postDelayed(this, 10_000)
        }
    }

    // OK tuşunu basılı tutma algılama
    private var okLongFired = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Graph.repo.account == null) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val ids = intent.getStringArrayListExtra("channels").orEmpty()
        val pick = intent.getIntExtra("pickPane", -1)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Accent)) {
                CompositionLocalProvider(LocalContentColor provides Color.White) {
                    Screen()
                }
            }
        }

        lifecycleScope.launch {
            val chs = runCatching { Graph.repo.liveChannels() }.getOrDefault(emptyList())
            categories = runCatching { Graph.repo.liveCategories() }.getOrDefault(emptyList())
            channels = chs
            ids.take(4).forEachIndexed { i, id -> panes[i] = chs.firstOrNull { it.id == id } }
            layout = if (ids.size > 2 && maxStreams >= 3) 4 else 2
            active = if (pick in 0 until layout) pick else 0
            for (i in 0 until 4) paneState[i] = if (panes[i] != null) "loading" else ""
            loaded = true
            startAll()
            if (pick in 0 until layout) pickerFor = pick
            showHints()
        }
    }

    override fun onStart() {
        super.onStart()
        if (loaded) startAll()
    }

    override fun onStop() {
        releaseAll()
        super.onStop()
    }

    // ---------------- Oynatıcılar ----------------

    private fun startAll() {
        handler.removeCallbacks(sleepCheck)
        handler.postDelayed(sleepCheck, 10_000)
        for (i in 0 until 4) {
            if (i < layout && i < maxStreams && panes[i] != null) ensurePlayer(i) else releasePlayer(i)
        }
        applyVolumes()
    }

    private fun releaseAll() {
        handler.removeCallbacksAndMessages(null)
        for (i in 0 until 4) releasePlayer(i)
    }

    private fun releasePlayer(i: Int) {
        players[i]?.release()
        players[i] = null
    }

    private fun ensurePlayer(i: Int) {
        val ch = panes[i] ?: return
        val existing = players[i]
        if (existing != null && existing.currentMediaItem?.mediaId == ch.id) return
        releasePlayer(i)
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(30_000)
        val p = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .build()
        if (layout == 4) {
            // 4'lü düzende çok kaliteli yayınlarda (HLS) daha düşük kaliteyi seç: TV dört görüntüyü kaldırabilsin
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setMaxVideoSize(1280, 720).build()
        }
        val item = MediaItem.Builder().setUri(ch.url).setMediaId(ch.id)
        if (ch.url.substringBefore('?').endsWith(".m3u8", true)) item.setMimeType(MimeTypes.APPLICATION_M3U8)
        p.setMediaItem(item.build())
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (players[i] !== p) return
                when (state) {
                    Player.STATE_READY -> {
                        paneState[i] = ""
                        retryCount[i] = 0
                    }
                    Player.STATE_ENDED -> handler.postDelayed({
                        if (players[i] === p) {
                            p.seekToDefaultPosition()
                            p.prepare()
                        }
                    }, 1_000)
                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (players[i] !== p) return
                val code = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                paneState[i] = when (code) {
                    401, 403 -> "Sunucu bağlantıyı reddetti (HTTP $code). Paketin bağlantı sınırı dolmuş olabilir."
                    404 -> "Kanal şu an yayında değil (HTTP 404)."
                    null -> "Bağlantı kurulamadı. Yeniden deneniyor…"
                    else -> "Sunucu hata verdi (HTTP $code)."
                }
                if (retryCount[i] < 3) {
                    retryCount[i]++
                    handler.postDelayed({
                        if (players[i] === p) {
                            p.seekToDefaultPosition()
                            p.prepare()
                        }
                    }, 2_500L * retryCount[i])
                }
            }
        })
        p.prepare()
        p.playWhenReady = true
        players[i] = p
        if (paneState[i].isEmpty()) paneState[i] = "loading"
    }

    private fun applyVolumes() {
        for (i in 0 until 4) players[i]?.volume = if (i == active) 1f else 0f
    }

    private fun selectPane(i: Int) {
        if (i !in 0 until layout || i == active) return
        active = i
        applyVolumes()
    }

    private fun setPaneChannel(i: Int, ch: LiveChannel?) {
        releasePlayer(i)
        panes[i] = ch
        retryCount[i] = 0
        paneState[i] = if (ch != null) "loading" else ""
        startAll()
    }

    private fun changeLayout(n: Int) {
        if (n == 4 && maxStreams < 3) {
            toast("Paketiniz aynı anda $maxStreams kanala izin veriyor; 4'lü düzen kullanılamaz.")
            return
        }
        // Düzen değişince oynatıcılar yeni kalite sınırıyla yeniden kurulsun
        for (i in 0 until 4) releasePlayer(i)
        layout = n
        if (active >= n) active = 0
        startAll()
    }

    /** Bölmedeki kanalı kendi kategorisinde bir önceki/sonrakiyle değiştir. */
    private fun zap(i: Int, delta: Int) {
        val cur = panes[i] ?: return
        val list = channels.filter { it.categoryId == cur.categoryId }.ifEmpty { channels }
        val idx = list.indexOfFirst { it.id == cur.id }
        if (idx < 0 || list.size < 2) return
        setPaneChannel(i, list[((idx + delta) % list.size + list.size) % list.size])
    }

    private fun goFullscreen() {
        val list = (0 until layout).mapNotNull { panes[it] }
        val cur = panes[active] ?: return
        releaseAll()
        play(list.map { it.toPlayItem() }, list.indexOf(cur).coerceAtLeast(0))
        finish()
    }

    private fun showHints() {
        hintsVisible = true
        handler.removeCallbacks(hideHints)
        handler.postDelayed(hideHints, 5_000)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    // ---------------- Tuşlar ----------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (pickerFor >= 0 || sheetOpen) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_MENU) {
                if (!down) {
                    pickerFor = -1
                    sheetOpen = false
                }
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (down) showHints()
        when (event.keyCode) {
            KeyEvent.KEYCODE_BACK -> {
                if (!down) finish()
                return true
            }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS, KeyEvent.KEYCODE_INFO -> {
                if (down && event.repeatCount == 0) sheetOpen = true
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (down) {
                    if (event.repeatCount == 0) {
                        okLongFired = false
                    } else if (!okLongFired && event.eventTime - event.downTime >= 550) {
                        okLongFired = true
                        sheetOpen = true
                    }
                } else if (!okLongFired) {
                    onOk()
                }
                return true
            }
        }
        if (!down) return super.dispatchKeyEvent(event)
        val col = active % 2
        val row = active / 2
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> selectPane(row * 2)
            KeyEvent.KEYCODE_DPAD_RIGHT -> selectPane(row * 2 + 1)
            KeyEvent.KEYCODE_DPAD_UP -> if (layout == 4) selectPane(col) else if (event.repeatCount == 0) zap(active, -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (layout == 4) selectPane(2 + col) else if (event.repeatCount == 0) zap(active, 1)
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> zap(active, -1)
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> zap(active, 1)
            else -> return super.dispatchKeyEvent(event)
        }
        return true
    }

    private fun onOk() {
        when {
            active >= maxStreams -> toast("Paketiniz aynı anda en fazla $maxStreams kanala izin veriyor.")
            panes[active] == null -> pickerFor = active
            else -> goFullscreen()
        }
    }

    // ---------------- Arayüz ----------------

    @Composable
    private fun Screen() {
        val now by rememberNow()
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (layout == 2) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Çoklu izleme", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(10.dp))
                        Text("${panes.take(2).count { it != null }} kanal", color = Muted, fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "Bağlantı ${players.count { it != null }} / $maxStreams",
                            fontSize = 12.sp,
                            color = Color(0xFFC7CFDB),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Panel)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(formatTime(now), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        for (i in 0 until 2) {
                            Pane(i, Modifier.weight(1f).aspectRatio(16f / 9f))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.height(64.dp))
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (r in 0 until 2) {
                        Row(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            for (c in 0 until 2) Pane(r * 2 + c, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }

            if (hintsVisible && pickerFor < 0 && !sheetOpen) {
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xEB0B0F17))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (layout == 4) {
                        Text("Çoklu izleme · 4'lü", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Hint("◀ ▶ ▲ ▼  Bölme seç")
                    } else {
                        Hint("◀ ▶  Bölme seç (ses ona geçer)")
                        Hint("▲ ▼  Kanal değiştir")
                    }
                    Hint("OK  Tam ekran")
                    Hint("OK basılı / MENU  Seçenekler")
                    Hint("Geri  Çık")
                }
            }

            if (sheetOpen) OptionsSheet()
            if (pickerFor >= 0) Picker(pickerFor)
        }
    }

    @Composable
    private fun Hint(text: String) {
        Text(text, fontSize = 12.sp, color = Color(0xFFC7CFDB), maxLines = 1)
    }

    @Composable
    private fun Pane(i: Int, modifier: Modifier) {
        val ch = panes[i]
        val p = players[i]
        val isActive = i == active
        val locked = i >= maxStreams
        val state = paneState[i]
        Box(
            modifier
                .clip(RoundedCornerShape(if (layout == 2) 10.dp else 0.dp))
                .background(if (ch == null) Color(0xFF0F1420) else Color(0xFF05070B))
                .border(3.dp, if (isActive) Color.White else Color.Transparent, RoundedCornerShape(if (layout == 2) 10.dp else 0.dp))
        ) {
            if (p != null) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            useController = false
                            isFocusable = false
                            isFocusableInTouchMode = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        }
                    },
                    update = { it.player = p },
                    onRelease = { it.player = null },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(3.dp),
                )
            }
            if (ch != null) {
                val epg by produceState(Graph.repo.peekShortEpg(ch.id), ch.id) {
                    if (value == null) value = runCatching { Graph.repo.shortEpg(ch) }.getOrDefault(emptyList())
                }
                val nowMs = System.currentTimeMillis()
                val program = epg?.firstOrNull { it.start <= nowMs && it.end > nowMs }
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xA6000000))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${ch.num}", color = Muted, fontSize = 12.sp)
                    Spacer(Modifier.width(6.dp))
                    Text(ch.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (program != null) {
                        Text("  ·  ${program.title}", fontSize = 12.sp, color = Color(0xFFC7CFDB), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(
                    if (isActive) "SES" else "sessiz",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isActive) Color.White else Muted,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isActive) FocusBlue else Color(0xA6000000))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
                if (state.isNotEmpty()) {
                    Text(
                        if (state == "loading") "Bağlanıyor…" else state,
                        fontSize = 13.sp,
                        color = Color(0xFFC7CFDB),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                    )
                }
            } else {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (locked) {
                        Text("Bağlantı sınırı", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text("Paketiniz aynı anda en fazla $maxStreams kanala izin veriyor", fontSize = 12.sp, color = Muted, textAlign = TextAlign.Center)
                    } else {
                        Box(
                            Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .border(2.dp, Color(0xFF5A6478), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { Text("+", fontSize = 24.sp, color = Color(0xFFC7CFDB)) }
                        Spacer(Modifier.height(8.dp))
                        Text("Kanal ekle", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("OK ile bu bölmeye kanal seç", fontSize = 12.sp, color = Muted)
                    }
                }
            }
        }
    }

    // ---------------- Seçenekler ----------------

    @Composable
    private fun OptionsSheet() {
        val fr = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(60)
            runCatching { fr.requestFocus() }
        }
        val ch = panes[active]
        val options = buildList<Pair<String, () -> Unit>> {
            if (active < maxStreams) add((if (ch == null) "Bu bölmeye kanal seç" else "Bu bölmenin kanalını değiştir") to { sheetOpen = false; pickerFor = active })
            if (ch != null) {
                add("Tam ekran izle" to { sheetOpen = false; goFullscreen() })
                add("Bölmeyi boşalt" to { sheetOpen = false; setPaneChannel(active, null) })
            }
            if (layout == 2) add("4'lü düzene geç" to { sheetOpen = false; changeLayout(4) })
            else add("2'li düzene geç" to { sheetOpen = false; changeLayout(2) })
            add("Çoklu izlemeden çık" to { finish() })
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x99000000)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .width(340.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Panel)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Bölme ${active + 1}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(ch?.name ?: "Boş bölme", color = Muted, fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
                options.forEachIndexed { idx, (label, action) ->
                    FocusCard(
                        onClick = action,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .then(if (idx == 0) Modifier.focusRequester(fr) else Modifier),
                        color = Color(0xFF222B3D),
                        focusedColor = FocusBlue,
                        focusScale = 1.02f,
                    ) { _ ->
                        Text(
                            label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(horizontal = 14.dp),
                        )
                    }
                }
            }
        }
    }

    // ---------------- Kanal seçici ----------------

    @Composable
    private fun Picker(pane: Int) {
        val store = Graph.store
        val accountId = Graph.repo.account?.id.orEmpty()
        val tabs = remember(categories) {
            listOf(Category(CAT_RECENT, "Son izlenenler"), Category(CAT_FAV, "Favoriler"), Category(CAT_ALL, "Tümü")) + categories
        }
        val startCat = (panes[pane] ?: panes.firstOrNull { it != null })?.categoryId
        var tab by remember(pane) {
            mutableIntStateOf(tabs.indexOfFirst { it.id == startCat }.takeIf { it >= 0 } ?: 2)
        }
        val favs = store.favorites.value
        val recents = store.recentLive.value
        val byId = remember(channels) { channels.associateBy { it.id } }
        val list = remember(tab, channels, tabs) {
            when (val id = tabs[tab].id) {
                CAT_ALL -> channels
                CAT_FAV -> channels.filter { favKey("live", accountId, it.id) in favs }
                CAT_RECENT -> recents.mapNotNull { k -> if (k.substringBefore('|') == accountId) byId[k.substringAfter('|')] else null }
                else -> channels.filter { it.categoryId == id }
            }
        }
        val current = panes[pane]
        val focusIndex = list.indexOfFirst { it.id == current?.id }.coerceAtLeast(0)
        val fr = remember { FocusRequester() }
        val listState = rememberLazyListState()
        LaunchedEffect(pane, tab) {
            listState.scrollToItem((focusIndex - 3).coerceAtLeast(0))
            delay(60)
            runCatching { fr.requestFocus() }
        }

        Column(
            Modifier
                .width(340.dp)
                .fillMaxHeight()
                .background(Color(0xF2080B12))
                .padding(horizontal = 14.dp, vertical = 18.dp)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.DirectionLeft -> { tab = (tab - 1 + tabs.size) % tabs.size; true }
                        Key.DirectionRight -> { tab = (tab + 1) % tabs.size; true }
                        else -> false
                    }
                }
        ) {
            Text("Bölme ${pane + 1} için kanal seç", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                if (layout == 2) (if (pane == 0) "Seçtiğin kanal soldaki bölmede açılır" else "Seçtiğin kanal sağdaki bölmede açılır")
                else "Seçtiğin kanal ${listOf("sol üst", "sağ üst", "sol alt", "sağ alt")[pane]} bölmede açılır",
                color = Muted,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("◀", color = Muted, fontSize = 13.sp)
                Text(
                    tabs[tab].name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF0B0F17),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
                Text("▶", color = Muted, fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                Text("${list.size} kanal", color = Muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(8.dp))
            if (list.isEmpty()) {
                Text("Bu listede kanal yok. ◀ ▶ ile başka bir kategoriye geçin.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(6.dp))
            }
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(2.dp),
                modifier = Modifier.weight(1f),
            ) {
                itemsIndexed(list, key = { _, c -> c.id }) { idx, c ->
                    val usedIn = (0 until layout).firstOrNull { it != pane && panes[it]?.id == c.id }
                    FocusCard(
                        onClick = {
                            pickerFor = -1
                            if (usedIn != null) setPaneChannel(usedIn, panes[pane])
                            setPaneChannel(pane, c)
                            selectPane(pane)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .then(if (idx == focusIndex) Modifier.focusRequester(fr) else Modifier),
                        color = Color.Transparent,
                        focusedColor = FocusBlue,
                        focusScale = 1.02f,
                    ) { focused ->
                        Row(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${c.num}", color = if (focused) Color.White else Muted, fontSize = 12.sp, modifier = Modifier.width(34.dp), maxLines = 1)
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0x22FFFFFF)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (c.logo.isNullOrBlank()) {
                                    Text(c.name.take(2).uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                } else {
                                    AsyncImage(c.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(2.dp))
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(c.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (usedIn != null) {
                                Text("BÖLME ${usedIn + 1}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (focused) Color.White else Gold)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("◀ ▶ Kategori    ▲ ▼ Kanal    OK Ekle    Geri Vazgeç", color = Muted, fontSize = 11.sp)
        }
    }
}
