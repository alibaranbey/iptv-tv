package com.kendi.iptvtv.player

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.kendi.iptvtv.data.EpgItem
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import android.graphics.Typeface
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.HistoryEntry
import com.kendi.iptvtv.data.USER_AGENT
import com.kendi.iptvtv.ui.friendly
import com.kendi.iptvtv.ui.dueReminder
import com.kendi.iptvtv.ui.toPlayItem
import com.kendi.iptvtv.data.Reminder
import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.Locale
import kotlin.math.roundToInt

/** Oynatılacak tek bir öğe (kanal, film veya bölüm). */
data class PlayItem(
    val title: String,
    val url: String,
    val isLive: Boolean,
    val resumeKey: String? = null,
    val subtitle: String? = null,
    val meta: WatchMeta? = null,
    /** Canlı kanal kimliği (yayın akışı, arşiv ve son izlenenler için) */
    val channelId: String? = null,
    val logo: String? = null,
)

/** "İzlemeye devam et" listesi için film/dizi bilgisi. */
data class WatchMeta(
    val kind: String,              // "movie" veya "series"
    val id: String,                // film id veya dizi id
    val title: String,             // film adı veya dizi adı
    val image: String?,
    val episodeId: String? = null,
    val season: Int = 0,
    val episode: Int = 0,
    val episodeTitle: String? = null,
    val wideImage: String? = null,
)

/** Oynatıcıya liste aktarmak için (büyük listeleri Intent ile taşımamak adına). */
object PlaybackQueue {
    var items: List<PlayItem> = emptyList()
    var index: Int = 0
}

fun Context.play(items: List<PlayItem>, index: Int) {
    if (items.isEmpty()) return
    PlaybackQueue.items = items
    PlaybackQueue.index = index.coerceIn(0, items.lastIndex)
    startActivity(Intent(this, PlayerActivity::class.java))
}

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var infoView: TextView
    private lateinit var statsView: TextView
    private lateinit var hintView: SkipHintView
    private lateinit var seekView: TextView

    /** Compose ile çizilen katman: canlı bilgi çubuğu, kanal listesi, ses/altyazı paneli, hata ekranı */
    private val ui = PlayerUiState()
    private lateinit var overlayView: ComposeView
    private val hideLiveBar = Runnable { ui.liveBarVisible = false }
    private val commitDigits = Runnable { jumpToNumber() }
    private var backConsumed = false
    /** "Baştan izle" ile arşive geçildiyse, Geri tuşuyla dönülecek canlı liste */
    private var liveBackup: Pair<List<PlayItem>, Int>? = null
    private var liveOkLong = false
    private var statsOn = false
    private val hideControls = Runnable { if (ui.panel is OverlayPanel.Controls) closePanel() }
    private var swallowUpKey = -1
    private var sleepWarned = false
    private val periodic = object : Runnable {
        override fun run() {
            checkSleepAndReminders()
            handler.postDelayed(this, 5_000)
        }
    }
    private var errorItem: PlayItem? = null
    private var errorPos = 0L

    private val overlayCallbacks = object : OverlayCallbacks {
        override fun onChannelPick(index: Int) {
            closePanel()
            if (index != PlaybackQueue.index && index in PlaybackQueue.items.indices) {
                PlaybackQueue.index = index
                playCurrent()
            } else {
                showLiveBar()
            }
        }

        override fun onChannelLongPick(index: Int) {
            val cur = current?.channelId ?: return
            val picked = PlaybackQueue.items.getOrNull(index)?.channelId ?: return
            closePanel()
            // Önce bu oynatıcının bağlantısını bırak, sonra çoklu izlemeyi aç
            releasePlayer()
            if (picked == cur) startMultiView(listOf(cur), pickPane = 1) else startMultiView(listOf(cur, picked))
            finish()
        }

        override fun onRetry() {
            val item = errorItem ?: current ?: return
            closePanel()
            retries = 0
            if (!item.isLive && errorPos > 0) resumeOverrideMs = errorPos
            playCurrent()
        }

        override fun onOpenVlc() {
            (errorItem ?: current)?.let { openExternal(it) }
        }

        override fun onClose() {
            finish()
        }

        override fun onPlayPause() {
            val p = player ?: return
            if (p.isPlaying) p.pause() else p.play()
            refreshControls()
            scheduleHideControls()
        }

        override fun onSeekBy(deltaMs: Long) {
            queueSeek(deltaMs)
            scheduleHideControls()
        }

        override fun onPrevItem() {
            if (PlaybackQueue.index <= 0) return
            savePosition()
            closePanel()
            PlaybackQueue.index--
            playCurrent()
        }

        override fun onNextItem() {
            closePanel()
            goNext()
        }

        override fun onControlCard(id: String) {
            scheduleHideControls()
            when (id) {
                "audio", "subs" -> openTrackMenu()
                "episodes" -> openPanel(OverlayPanel.Channels(PlaybackQueue.items, PlaybackQueue.index, title = "BÖLÜMLER"))
                "speed" -> {
                    val speeds = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)
                    val i = speeds.indexOfFirst { kotlin.math.abs(it - Graph.playbackSpeed) < 0.01f }
                    Graph.playbackSpeed = speeds[(i + 1) % speeds.size]
                    player?.setPlaybackSpeed(Graph.playbackSpeed)
                }
                "aspect" -> {
                    Graph.resizeMode = (Graph.resizeMode + 1) % 3
                    applyResizeMode()
                }
                "sleep" -> {
                    val steps = listOf(0, 30, 60, 90, 120)
                    val cur = if (Graph.sleepAt > 0) Graph.sleepMinutes else 0
                    val m = steps[(steps.indexOf(cur).coerceAtLeast(0) + 1) % steps.size]
                    Graph.sleepMinutes = m
                    Graph.sleepAt = if (m == 0) 0 else System.currentTimeMillis() + m * 60_000L
                    sleepWarned = false
                }
                "stats" -> {
                    statsOn = !statsOn
                    if (statsOn) showStats() else hideStats()
                }
            }
            refreshControls()
        }
    }

    private fun scheduleHideControls() {
        handler.removeCallbacks(hideControls)
        handler.postDelayed(hideControls, 6_000)
    }

    private fun applyResizeMode() {
        playerView.resizeMode = when (Graph.resizeMode) {
            1 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            2 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
            else -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
    }

    /** Dizi/film kontrollerini açar; [focusCards] ise odak alttaki ayar kartlarında başlar. */
    private fun openControls(focusCards: Boolean) {
        val item = current ?: return
        if (item.isLive || player == null) return
        refreshControls(force = true)
        openPanel(OverlayPanel.Controls(focusCards))
        scheduleHideControls()
    }

    /** Kontrollerdeki süre, kalite ve ayar bilgilerini tazeler (açıkken yarım saniyede bir). */
    private fun refreshControls(force: Boolean = false) {
        if (!force && ui.panel !is OverlayPanel.Controls) return
        val p = player ?: return
        val item = current ?: return
        if (item.isLive) {
            ui.controls = null
            return
        }
        val dur = p.duration.takeIf { it > 0 } ?: 0L
        val pos = p.currentPosition
        val chips = mutableListOf<String>()
        p.videoFormat?.let { v ->
            if (v.height > 0) chips += "${v.height}p"
            if (v.frameRate > 0) chips += "${kotlin.math.round(v.frameRate).toInt()} FPS"
        }
        p.audioFormat?.let { a ->
            listOfNotNull(codecName(a.sampleMimeType), channelsLabel(a.channelCount)).joinToString(" ").takeIf { it.isNotBlank() }?.let { chips += it.uppercase() }
        }
        var audioLabel = "Varsayılan"
        var subLabel = "Kapalı"
        for (g in p.currentTracks.groups) for (i in 0 until g.length) {
            if (!g.isTrackSelected(i)) continue
            val f = g.getTrackFormat(i)
            val name = languageName(f.language) ?: f.label
            if (g.type == C.TRACK_TYPE_AUDIO && name != null) audioLabel = name + (channelsLabel(f.channelCount)?.let { " $it" } ?: "")
            if (g.type == C.TRACK_TYPE_TEXT && name != null) subLabel = name
        }
        val m = item.meta
        val episode = isEpisode(item)
        val cards = mutableListOf(
            ControlCard("audio", "♪", "Ses", audioLabel),
            ControlCard("subs", "T", "Altyazı", subLabel),
        )
        if (episode) cards += ControlCard("episodes", "≡", "Bölümler", "${PlaybackQueue.items.size} bölüm")
        cards += ControlCard("speed", "×", "Hız", "${Graph.playbackSpeed.toString().removeSuffix(".0")}x")
        cards += ControlCard("aspect", "▭", "Görüntü", listOf("Sığdır", "Doldur", "Esnet")[Graph.resizeMode])
        cards += ControlCard(
            "sleep", "☾", "Uyku",
            if (Graph.sleepAt > 0) "${((Graph.sleepAt - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)} dk" else "Kapalı",
        )
        cards += ControlCard("stats", "i", "Ayrıntılar", if (statsOn) "Açık" else "Kapalı")
        val endsAt = if (dur > 0) {
            val left = ((dur - pos) / Graph.playbackSpeed.coerceAtLeast(0.25f)).toLong()
            com.kendi.iptvtv.ui.formatTime(System.currentTimeMillis() + left)
        } else null
        ui.controls = ControlsInfo(
            title = m?.title ?: item.title,
            subtitle = if (m?.kind == "series") {
                "Sezon ${m.season} · Bölüm ${m.episode}" + (m.episodeTitle?.let { " — $it" } ?: "")
            } else item.subtitle,
            positionMs = pos,
            durationMs = dur,
            bufferedMs = p.bufferedPosition,
            playing = p.isPlaying,
            chips = chips,
            endsAt = endsAt,
            hasPrev = episode && PlaybackQueue.index > 0,
            hasNext = episode && hasNext(),
            cards = cards,
        )
    }

    /** Ses kanalı değişince görüntü donmasın diye bulunulan noktaya yeniden konumlan. */
    private var lastAudioOverride: String? = null
    private val resyncAfterAudioChange = Runnable {
        val p = player
        if (p != null && p.playbackState != Player.STATE_IDLE && p.playbackState != Player.STATE_ENDED) {
            p.setSeekParameters(SeekParameters.PREVIOUS_SYNC)   // ileri atlamasın, bir önceki tam kareye dönsün
            p.seekTo(p.currentPosition)
            p.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        }
    }

    /** Kendi altyazı katmanımız: tüm ekranı kaplar, böylece boyut videonun en-boy oranından etkilenmez. */
    private lateinit var subtitleOverlay: SubtitleView

    // ---- Biriktirilmiş sarma (art arda basışlar tek sarmada uygulanır) ----
    private var seekBase = -1L
    private var pendingSeekMs = 0L
    private val hideSeek = Runnable { seekView.visibility = View.GONE }
    private val applySeek = Runnable {
        val p = player
        if (p != null && seekBase >= 0) {
            p.seekTo(clampSeek(seekBase + pendingSeekMs, p.duration))
        }
        seekBase = -1L
        pendingSeekMs = 0L
        handler.postDelayed(hideSeek, 1_200)
    }

    // ---- İntroyu geç / Sonraki bölüm ----
    private enum class Hint { NONE, INTRO, NEXT }
    private var hint = Hint.NONE
    private var introHintUntil = 0L        // intro ipucunun gizleneceği an (uptime)
    private var nextCancelled = false      // kullanıcı bu bölümde geri sayımı iptal etti
    private var countdownMs = 0L           // kalan geri sayım (yalnızca oynarken azalır)
    private val TICK_MS = 500L
    private val COUNTDOWN_MS = 10_000L
    private val INTRO_WINDOW_MS = 5 * 60_000L

    private val ticker = object : Runnable {
        override fun run() {
            refreshControls()
            tick()
            handler.postDelayed(this, TICK_MS)
        }
    }
    private var bandwidthMeter: DefaultBandwidthMeter? = null
    private val refreshStats = object : Runnable {
        override fun run() {
            if (statsView.visibility == View.VISIBLE) {
                statsView.text = statsText()
                handler.postDelayed(this, 1_000)
            }
        }
    }
    private val handler = Handler(Looper.getMainLooper())
    private var retries = 0
    private val hideInfo = Runnable { infoView.visibility = View.GONE }

    private val current: PlayItem?
        get() = PlaybackQueue.items.getOrNull(PlaybackQueue.index)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (PlaybackQueue.items.isEmpty()) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
            controllerShowTimeoutMs = 4000
            keepScreenOn = true
            setShowSubtitleButton(true)
            // Kontroller açılınca sağ üstte görüntü/ses/altyazı bilgisini göster
            // Ayrıntılar (görüntü/ses bilgisi) artık kontrollerdeki "Ayrıntılar" kartıyla açılıp kapanıyor
        }
        applyResizeMode()
        infoView = TextView(this).apply {
            textSize = 22f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xCC000000.toInt())
            setPadding(36, 18, 36, 18)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            ).apply { setMargins(48, 40, 48, 0) }
        }
        statsView = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xCC000000.toInt())
            setPadding(28, 16, 28, 16)
            setLineSpacing(0f, 1.15f)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END,
            ).apply { setMargins(48, 130, 48, 0) }
        }
        subtitleOverlay = SubtitleView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        // Oynatıcının kendi altyazı alanı video karesinin içinde kalıyor; onu gizleyip kendimizinkini kullanıyoruz
        playerView.subtitleView?.visibility = View.GONE
        applySubtitleStyle()
        hintView = SkipHintView(this).apply {
            val d = resources.displayMetrics.density
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END,
            ).apply { setMargins(0, 0, (40 * d).toInt(), (84 * d).toInt()) }
        }
        root.addView(playerView)
        root.addView(subtitleOverlay)
        root.addView(infoView)
        root.addView(statsView)
        seekView = TextView(this).apply {
            textSize = 26f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xCC000000.toInt())
            setPadding(44, 22, 44, 22)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        }
        root.addView(hintView)
        root.addView(seekView)
        overlayView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { PlayerOverlay(ui, overlayCallbacks) }
        }
        root.addView(overlayView)
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        if (PlaybackQueue.items.isNotEmpty() && player == null) initPlayer()
    }

    override fun onStop() {
        savePosition()
        releasePlayer()
        super.onStop()
    }

    private fun initPlayer() {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(30_000)
            .setReadTimeoutMs(60_000)
        val mediaSourceFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(this, httpFactory))
        val renderers = buildRenderersFactory().setEnableDecoderFallback(true)
        val meter = DefaultBandwidthMeter.Builder(this).build()
        bandwidthMeter = meter

        // Son 30 saniyeyi bellekte tut: kısa geri sarmalar internetten yeniden indirmeden anında olur
        val buffers = when (Graph.store.bufferMode) {
            "high" -> intArrayOf(60_000, 120_000, 5_000, 10_000)
            "max" -> intArrayOf(90_000, 180_000, 10_000, 20_000)
            else -> intArrayOf(
                DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
        }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(buffers[0], buffers[1], buffers[2], buffers[3])
            .setBackBuffer(30_000, true)
            .build()

        val p = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(mediaSourceFactory)
            .setBandwidthMeter(meter)
            .setLoadControl(loadControl)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        // Sararken en yakın anahtar kareye git: donma olmaz, ses ve görüntü aynı noktadan başlar
        p.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        p.trackSelectionParameters = trackPreferences(p.trackSelectionParameters)
        p.addListener(listener)
        playerView.player = p
        player = p
        playCurrent()
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, TICK_MS)
        handler.removeCallbacks(periodic)
        handler.postDelayed(periodic, 2_000)
    }

    /** Uyku zamanlayıcısı ve program hatırlatmaları (5 sn'de bir). */
    private fun checkSleepAndReminders() {
        val now = System.currentTimeMillis()
        val sleepAt = Graph.sleepAt
        if (sleepAt > 0) {
            val left = sleepAt - now
            if (left <= 0) {
                Graph.sleepAt = 0
                Graph.sleepMinutes = 0
                savePosition()
                finishAffinity()
                return
            }
            if (left <= 60_000 && !sleepWarned) {
                sleepWarned = true
                infoView.text = "Uyku zamanlayıcısı: yayın 1 dakika sonra kapanacak"
                infoView.visibility = View.VISIBLE
                handler.removeCallbacks(hideInfo)
                handler.postDelayed(hideInfo, 10_000)
            }
        }

        val r = dueReminder(now)
        if (r == null) {
            ui.reminder = null
            return
        }
        val cur = current
        if (cur != null && cur.isLive && cur.channelId == r.channelId && now >= r.start) {
            Graph.store.removeReminder(r.key)   // zaten o kanaldayız
            ui.reminder = null
            return
        }
        if (now >= r.start && Graph.store.reminderAutoSwitch && ui.panel is OverlayPanel.None) {
            goToReminder(r)
            return
        }
        ui.reminder = r
    }

    private fun goToReminder(r: Reminder) {
        Graph.store.removeReminder(r.key)
        ui.reminder = null
        val idx = PlaybackQueue.items.indexOfFirst { it.isLive && it.channelId == r.channelId }
        if (idx >= 0) {
            PlaybackQueue.index = idx
        } else {
            val ch = Graph.repo.cachedChannel(r.channelId) ?: run {
                toast("${r.channelName} listede bulunamadı")
                return
            }
            savePosition()
            liveBackup = null
            PlaybackQueue.items = listOf(ch.toPlayItem())
            PlaybackQueue.index = 0
        }
        toast("Hatırlatma: ${r.title} · ${r.channelName}")
        playCurrent()
    }

    /** Ses uyumluluk modunda Dolby/DTS aktarımı kapatılır; ses cihazın kendi çözücüsüyle PCM'e çevrilir. */
    @Suppress("DEPRECATION")
    private fun buildRenderersFactory(): DefaultRenderersFactory {
        if (!Graph.store.audioCompat) return DefaultRenderersFactory(this)
        return object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder()
                .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
        }
    }

    private fun clampSeek(target: Long, duration: Long): Long =
        if (duration > 0) target.coerceIn(0L, (duration - 3_000).coerceAtLeast(0L)) else target.coerceAtLeast(0L)

    /** Sarma isteğini biriktirir; son basıştan 650 ms sonra tek seferde sarar. */
    private fun queueSeek(delta: Long) {
        val p = player ?: return
        if (seekBase < 0) seekBase = p.currentPosition
        pendingSeekMs += delta
        val d = p.duration
        val target = clampSeek(seekBase + pendingSeekMs, d)
        val sign = if (pendingSeekMs >= 0) "⏩  +" else "⏪  −"
        val total = if (d > 0) " / ${formatMs(d)}" else ""
        seekView.text = "$sign${kotlin.math.abs(pendingSeekMs) / 1000} sn     ${formatMs(target)}$total"
        seekView.visibility = View.VISIBLE
        handler.removeCallbacks(hideSeek)
        handler.removeCallbacks(applySeek)
        handler.postDelayed(applySeek, 650)
        if (playerView.isControllerFullyVisible) playerView.showController()
    }

    private fun releasePlayer() {
        handler.removeCallbacksAndMessages(null)
        seekBase = -1L
        pendingSeekMs = 0L
        player?.let {
            it.removeListener(listener)
            it.release()
        }
        player = null
        if (::playerView.isInitialized) playerView.player = null
    }

    /** "Tekrar dene"de hatanın olduğu saniyeden devam etmek için (−1: kayıtlı konumu kullan) */
    private var resumeOverrideMs = -1L

    private fun playCurrent() {
        val p = player ?: return
        val item = current ?: return
        retries = 0

        val builder = MediaItem.Builder()
            .setUri(item.url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(item.title).build())
        if (item.url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }

        var startPos = 0L
        if (!item.isLive && resumeOverrideMs >= 0) {
            startPos = resumeOverrideMs
            resumeOverrideMs = -1L
        } else if (!item.isLive && item.resumeKey != null) {
            startPos = Graph.store.position(item.resumeKey)
            if (startPos > 5_000) toast("Kaldığınız yerden devam ediliyor (${formatMs(startPos)})")
        }

        subtitleOverlay.setCues(emptyList())
        // Her yeni içerikte ayarlardaki (ve dizi için kaydedilmiş) ses/altyazı tercihleri yeniden uygulanır
        p.trackSelectionParameters = trackPreferences(
            p.trackSelectionParameters.buildUpon().clearOverrides().build()
        )
        lastAudioOverride = null
        p.setMediaItem(builder.build(), startPos)
        p.prepare()
        p.playWhenReady = true

        recordHistory(item, startPos, 0)

        // Dizi bölümüyse ve başlardaysak "İntroyu geç" ipucunu 25 saniye göster
        nextCancelled = false
        countdownMs = COUNTDOWN_MS
        setHint(Hint.NONE)
        if (isEpisode(item) && startPos < INTRO_WINDOW_MS && Graph.store.introHint) {
            introHintUntil = android.os.SystemClock.uptimeMillis() + 25_000
            setHint(Hint.INTRO)
        }

        playerView.setShowFastForwardButton(!item.isLive)
        playerView.setShowRewindButton(!item.isLive)
        // Kendi kontrollerimizi kullanıyoruz; oynatıcının hazır kontrol çubuğu kapalı
        playerView.useController = false
        player?.setPlaybackSpeed(if (item.isLive) 1f else Graph.playbackSpeed)
        if (item.isLive) {
            playerView.hideController()
            infoView.visibility = View.GONE
            val acc = Graph.repo.account?.id
            if (acc != null && item.channelId != null) Graph.store.addRecentLive(acc, item.channelId)
            val ch = item.channelId?.let { Graph.repo.cachedChannel(it) }
            val cached = ch?.let { Graph.repo.peekShortEpg(it.id) }
            ui.liveBar = liveBarInfo(item, cached, ch?.archive == true)
            showLiveBar()
            if (ch != null) {
                lifecycleScope.launch {
                    val epg = runCatching { Graph.repo.shortEpg(ch) }.getOrDefault(emptyList())
                    if (current == item) ui.liveBar = liveBarInfo(item, epg, ch.archive)
                }
            }
        } else {
            ui.liveBar = null
            ui.liveBarVisible = false
            showInfo(item)
        }
    }

    private fun liveBarInfo(item: PlayItem, epg: List<EpgItem>?, archive: Boolean): LiveBarInfo {
        val now = System.currentTimeMillis()
        val list = epg.orEmpty().filter { it.end > now }
        val cur = list.firstOrNull { it.start <= now }
        return LiveBarInfo(
            num = item.subtitle.orEmpty(),
            name = item.title,
            logo = item.logo,
            quality = currentQuality(),
            now = cur,
            next = list.filter { it !== cur }.take(2),
            archive = archive,
        )
    }

    private fun currentQuality(): String? {
        val v = player?.videoFormat ?: return null
        if (v.width <= 0 || v.height <= 0) return null
        return when (qualityLabel(v.width, v.height)) {
            "Full HD" -> "FHD"
            else -> qualityLabel(v.width, v.height)
        }
    }

    private fun showLiveBar() {
        ui.liveBar?.let { b -> ui.liveBar = b.copy(quality = currentQuality() ?: b.quality) }
        ui.liveBarVisible = true
        handler.removeCallbacks(hideLiveBar)
        handler.postDelayed(hideLiveBar, 5_000)
    }

    // ---------------- Katman panelleri ----------------

    private fun openPanel(panel: OverlayPanel) {
        playerView.hideController()
        setHint(Hint.NONE)
        handler.removeCallbacks(hideLiveBar)
        ui.panel = panel
        overlayView.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        overlayView.requestFocus()
    }

    private fun closePanel() {
        ui.panel = OverlayPanel.None
        overlayView.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        playerView.requestFocus()
        if (ui.liveBarVisible) {
            handler.removeCallbacks(hideLiveBar)
            handler.postDelayed(hideLiveBar, 4_000)
        }
    }

    private fun openChannelList() {
        val items = PlaybackQueue.items
        if (items.size <= 1) {
            showLiveBar()
            return
        }
        openPanel(OverlayPanel.Channels(items, PlaybackQueue.index, Graph.repo.multiViewAvailable))
    }

    /** Numara tuşlarıyla yazılan kanala geç. */
    private fun jumpToNumber() {
        val digits = ui.digits
        ui.digits = ""
        if (digits.isEmpty()) return
        val target = digits.trimStart('0').ifEmpty { "0" }
        val idx = PlaybackQueue.items.indexOfFirst { it.subtitle?.trimStart('0')?.ifEmpty { "0" } == target }
        if (idx < 0) {
            toast("$digits numaralı kanal bu listede yok")
        } else if (idx != PlaybackQueue.index) {
            PlaybackQueue.index = idx
            playCurrent()
        }
    }

    /** Arşivli kanalda şu anki programı baştan aç; Geri tuşu canlı yayına döndürür. */
    private fun startOverFromArchive() {
        val item = current ?: return
        val ch = item.channelId?.let { Graph.repo.cachedChannel(it) }
        val program = ui.liveBar?.now
        val url = if (ch != null && program != null) Graph.repo.catchupUrl(ch, program) else null
        if (ch == null || program == null || url == null) {
            toast(if (ch?.archive == true) "Bu programın yayın akışı bilgisi yok" else "Bu kanalda arşiv yok")
            return
        }
        liveBackup = PlaybackQueue.items to PlaybackQueue.index
        PlaybackQueue.items = listOf(
            PlayItem(
                title = program.title.ifBlank { ch.name },
                url = url,
                isLive = false,
                subtitle = "${ch.name} · baştan izleniyor (Geri: canlıya dön)",
                channelId = ch.id,
                logo = ch.logo,
            )
        )
        PlaybackQueue.index = 0
        playCurrent()
    }

    private fun backToLive(): Boolean {
        val backup = liveBackup ?: return false
        liveBackup = null
        PlaybackQueue.items = backup.first
        PlaybackQueue.index = backup.second
        playCurrent()
        return true
    }

    /** Ses ve altyazı panelini açar (veya açıksa günceller). */
    private fun openTrackMenu() {
        if (player == null) return
        openPanel(OverlayPanel.Tracks(buildTrackMenu()))
    }

    private fun refreshTrackMenu() {
        if (ui.panel is OverlayPanel.Tracks) ui.panel = OverlayPanel.Tracks(buildTrackMenu())
    }

    private val listener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            val item = current ?: return
            val p = player ?: return
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                p.seekToDefaultPosition()
                p.prepare()
                return
            }
            // Dosya türü/içerik hatası tekrar denemeyle düzelmez: hemen nedenini göster
            val parsingError = error.errorCode in
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED..PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
            // Bağlantı hatalarında dizi/filmde daha sabırlı ol: 5 deneme, giderek artan bekleme
            val maxRetries = if (item.isLive) 3 else 5
            if (!(parsingError && !item.isLive) && retries < maxRetries) {
                retries++
                if (!item.isLive) {
                    infoView.text = "Bağlantı yeniden kuruluyor…  ($retries/$maxRetries)"
                    infoView.visibility = View.VISIBLE
                    handler.removeCallbacks(hideInfo)
                    handler.postDelayed(hideInfo, 2_000L * retries + 3_000)
                }
                handler.postDelayed({
                    player?.let {
                        if (item.isLive) it.seekToDefaultPosition()
                        it.prepare()
                    }
                }, (if (item.isLive) 1_500L else 2_000L) * retries)
                return
            }
            diagnoseAndShow(error, item, p.currentPosition)
        }

        override fun onTracksChanged(tracks: Tracks) {
            refreshTrackMenu()
        }

        override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
            ui.liveBar?.let { b -> currentQuality()?.let { q -> if (q != b.quality) ui.liveBar = b.copy(quality = q) } }
        }

        override fun onCues(cueGroup: CueGroup) {
            val scale = bitmapSubtitleScale
            subtitleOverlay.setCues(cueGroup.cues.map { scaleBitmapCue(it, scale) })
        }

        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
            // Ses kanalı elle değiştirildiyse (▼ menüsü veya kontrol çubuğu) görüntüyle yeniden eşle
            val audioOverride = parameters.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }
            val audioKey = audioOverride?.let { "${it.mediaTrackGroup.id}:${it.trackIndices}" }
            if (audioKey != null && audioKey != lastAudioOverride) {
                lastAudioOverride = audioKey
                handler.removeCallbacks(resyncAfterAudioChange)
                handler.postDelayed(resyncAfterAudioChange, 600)
            }

            // Kullanıcı kontrollerden bir altyazı dili seçtiyse hatırla
            val override = parameters.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_TEXT } ?: return
            val index = override.trackIndices.firstOrNull() ?: return
            val lang = override.mediaTrackGroup.getFormat(index).language ?: return
            Graph.store.lastSubtitleLang = lang.substringBefore('-').lowercase(Locale.ROOT)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) retries = 0
            if (playbackState != Player.STATE_ENDED) return
            val item = current ?: return
            if (item.isLive) {
                // Canlı yayın akışı kapandıysa yeniden bağlan
                handler.postDelayed({ playCurrent() }, 1_000)
                return
            }
            item.resumeKey?.let { Graph.store.savePosition(it, 0) }
            val mode = Graph.store.nextMode
            if (!hasNext() || mode == "off") {
                finish()
            } else if (mode == "auto" && !nextCancelled) {
                goNext()
            } else {
                // Otomatik geçiş kapalı/iptal: kullanıcı OK ile geçebilir
                setHint(Hint.NEXT)
                showNextCard(null, 0f)
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Açık bir panel varsa tuşlar ona gider; Geri paneli kapatır (hata ekranında oynatıcıyı kapatır)
        if (ui.panel is OverlayPanel.Controls && event.action == KeyEvent.ACTION_DOWN) scheduleHideControls()
        if (ui.panel !is OverlayPanel.None) {
            val isBack = event.keyCode == KeyEvent.KEYCODE_BACK
            val isMenu = ui.panel is OverlayPanel.Tracks && (event.keyCode == KeyEvent.KEYCODE_MENU ||
                event.keyCode == KeyEvent.KEYCODE_CAPTIONS || event.keyCode == KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK)
            if (isBack || isMenu) {
                if (event.action == KeyEvent.ACTION_UP) {
                    if (ui.panel is OverlayPanel.Error) finish() else closePanel()
                }
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == swallowUpKey) {
            swallowUpKey = -1
            return true
        }
        val reminder = ui.reminder
        if (reminder != null) {
            val k = event.keyCode
            val isOk = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER
            if (isOk || k == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    swallowUpKey = k
                    if (isOk) goToReminder(reminder) else {
                        Graph.store.removeReminder(reminder.key)
                        ui.reminder = null
                    }
                }
                return true
            }
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                // Önce açık bilgi çubuğunu kapat, arşivden izlerken canlıya dön
                if (ui.liveBarVisible && current?.isLive == true) {
                    ui.liveBarVisible = false
                    backConsumed = true
                    return true
                }
                if (liveBackup != null && backToLive()) {
                    backConsumed = true
                    return true
                }
            }
            if (event.action == KeyEvent.ACTION_UP && backConsumed) {
                backConsumed = false
                return true
            }
        }
        val item = current
        if (item != null && item.isLive && event.action == KeyEvent.ACTION_UP &&
            (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER ||
                event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
        ) {
            if (!liveOkLong) {
                if (ui.digits.isNotEmpty()) {
                    handler.removeCallbacks(commitDigits)
                    jumpToNumber()
                } else {
                    openChannelList()
                }
            }
            liveOkLong = false
            return true
        }
        if (item != null && item.isLive && event.action == KeyEvent.ACTION_DOWN) {
            val code = event.keyCode
            when {
                code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                    if (event.repeatCount == 0 && ui.digits.length < 4) ui.digits += (code - KeyEvent.KEYCODE_0).toString()
                    handler.removeCallbacks(commitDigits)
                    handler.postDelayed(commitDigits, 1_500)
                    return true
                }
                code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    // Kısa basış: kanal listesi (bırakınca). Basılı tutma: ses, altyazı ve uyku menüsü
                    if (event.repeatCount == 0) {
                        liveOkLong = false
                    } else if (!liveOkLong && event.eventTime - event.downTime >= 550) {
                        liveOkLong = true
                        openTrackMenu()
                    }
                    return true
                }
                code == KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (event.repeatCount == 0) {
                        if (ui.liveBarVisible && ui.liveBar?.archive == true) startOverFromArchive() else showLiveBar()
                    }
                    return true
                }
                code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_INFO || code == KeyEvent.KEYCODE_GUIDE -> {
                    if (event.repeatCount == 0) showLiveBar()
                    return true
                }
            }
        }
        // Dizi/film: sağ-sol ve ileri-geri tuşları birikimli sarar (basılı tutunca 30 sn adım)
        if (item != null && !item.isLive && event.action == KeyEvent.ACTION_DOWN) {
            val controllerVisible = playerView.isControllerFullyVisible
            val step = if (event.repeatCount > 0) 30_000L else 10_000L
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    queueSeek(step); return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    queueSeek(-step); return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (!controllerVisible) {
                    queueSeek(step); return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> if (!controllerVisible) {
                    queueSeek(-step); return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (controllerVisible) {
                    // Kontrol çubuğundaki ileri/geri düğmeleri de birikimli sarsın
                    when (currentFocus?.id) {
                        androidx.media3.ui.R.id.exo_ffwd, androidx.media3.ui.R.id.exo_ffwd_with_amount -> {
                            if (event.repeatCount == 0) queueSeek(10_000); return true
                        }
                        androidx.media3.ui.R.id.exo_rew, androidx.media3.ui.R.id.exo_rew_with_amount -> {
                            if (event.repeatCount == 0) queueSeek(-10_000); return true
                        }
                    }
                }
            }
        }
        if (hint != Hint.NONE && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            !playerView.isControllerFullyVisible
        ) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (hint == Hint.INTRO) skipIntro() else goNext()
                    return true
                }
                KeyEvent.KEYCODE_BACK -> {
                    if (hint == Hint.NEXT) nextCancelled = true
                    setHint(Hint.NONE)
                    return true
                }
            }
        }
        if (item != null && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                // Kumandada varsa: menü / altyazı / ses tuşları her zaman menüyü açar
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_CAPTIONS,
                KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK, KeyEvent.KEYCODE_SETTINGS -> {
                    openTrackMenu(); return true
                }
                // Dizi/filmde: aşağı tuşu kontrolleri ayar kartlarıyla, OK ve yukarı oynat düğmesiyle açar
                KeyEvent.KEYCODE_DPAD_DOWN -> if (!item.isLive) {
                    openControls(focusCards = true); return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_DPAD_UP -> if (!item.isLive) {
                    openControls(focusCards = false); return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> if (!item.isLive) {
                    player?.let { p ->
                        when (event.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_PLAY -> p.play()
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> p.pause()
                            else -> if (p.isPlaying) p.pause() else p.play()
                        }
                    }
                    openControls(focusCards = false); return true
                }
            }
        }
        if (item != null && item.isLive && event.action == KeyEvent.ACTION_DOWN) {
            val controllerVisible = playerView.isControllerFullyVisible
            when (event.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                    zap(+1); return true
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                    zap(-1); return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> if (!controllerVisible) {
                    zap(-1); return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (!controllerVisible) {
                    zap(+1); return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun isEpisode(item: PlayItem) = !item.isLive && PlaybackQueue.items.size > 1

    private fun hasNext() = PlaybackQueue.index < PlaybackQueue.items.lastIndex

    private fun setHint(h: Hint) {
        hint = h
        when (h) {
            Hint.NONE -> hintView.hideAll()
            Hint.INTRO -> hintView.showIntro()
            Hint.NEXT -> Unit   // içeriği showNextCard ile güncellenir
        }
    }

    /** Sonraki bölüm kartını kuyruktaki bir sonraki öğenin bilgisiyle gösterir. */
    private fun showNextCard(secondsLeft: Int?, fraction: Float) {
        val next = PlaybackQueue.items.getOrNull(PlaybackQueue.index + 1) ?: return
        val sub = listOfNotNull(next.subtitle, next.meta?.title).joinToString("  ·  ").ifBlank { null }
        hintView.showNext(next.title, sub, secondsLeft, fraction)
    }

    private fun skipIntro() {
        val p = player ?: return
        val target = p.currentPosition + Graph.store.introSkipSec * 1000L
        val d = p.duration
        p.seekTo(if (d > 0) minOf(target, d - 5_000) else target)
        setHint(Hint.NONE)
    }

    private fun goNext() {
        if (!hasNext()) return
        current?.resumeKey?.let { Graph.store.savePosition(it, 0) }
        PlaybackQueue.index++
        playCurrent()
    }

    /** Her yarım saniyede: intro ipucunun süresi ve bölüm sonu geri sayımı. */
    private fun tick() {
        val p = player ?: return
        val item = current ?: return
        if (!isEpisode(item)) return
        val pos = p.currentPosition
        val dur = p.duration

        if (hint == Hint.INTRO &&
            (android.os.SystemClock.uptimeMillis() > introHintUntil || pos > INTRO_WINDOW_MS)
        ) {
            setHint(Hint.NONE)
        }

        val mode = Graph.store.nextMode
        if (mode == "off") {
            if (hint == Hint.NEXT) setHint(Hint.NONE)
            return
        }
        if (!hasNext() || nextCancelled || dur <= 0 || dur < 5 * 60_000L) return
        val remaining = dur - pos
        if (remaining > Graph.store.nextEpisodeSec * 1000L) {
            if (hint == Hint.NEXT) setHint(Hint.NONE)   // kullanıcı geri sardıysa
            countdownMs = COUNTDOWN_MS
            return
        }
        if (mode == "auto") {
            if (p.isPlaying) countdownMs -= TICK_MS
            if (countdownMs <= 0) {
                goNext()
                return
            }
            val sec = ((countdownMs + 999) / 1000).toInt()
            showNextCard(sec, 1f - countdownMs.toFloat() / COUNTDOWN_MS)
        } else {
            showNextCard(null, 0f)
        }
        if (hint != Hint.NEXT) setHint(Hint.NEXT)
    }

    /** Ses ve altyazı paneli içeriği: mevcut parçalar, seçili olanlar ve dizi başına hatırlama. */
    private fun buildTrackMenu(): TrackMenuData {
        val p = player!!
        val cur = current
        val store = Graph.store
        val seriesId = cur?.meta?.takeIf { it.kind == "series" }?.id

        fun langOf(f: Format): String? = f.language?.takeIf { it.isNotBlank() && it != "und" }
            ?.substringBefore('-')?.lowercase(Locale.ROOT)

        fun select(group: Tracks.Group, index: Int, type: Int) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(type, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                .build()
        }

        fun rememberChoice(audio: String?, sub: String?) {
            if (seriesId == null) return
            val saved = store.seriesTracks(seriesId) ?: return
            store.setSeriesTracks(seriesId, audio ?: saved.first, sub ?: saved.second)
        }

        val groups = p.currentTracks.groups

        val audio = mutableListOf<TrackChoice>()
        groups.filter { it.type == C.TRACK_TYPE_AUDIO }.forEachIndexed { gi, g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val name = languageName(f.language)
                val title = f.label?.takeIf { it.isNotBlank() } ?: name ?: "Ses ${gi + 1}"
                val sub = listOfNotNull(
                    name?.takeIf { it != title },
                    codecName(f.sampleMimeType),
                    channelsLabel(f.channelCount),
                ).joinToString(" · ")
                audio += TrackChoice(title, sub, g.isTrackSelected(i)) {
                    select(g, i, C.TRACK_TYPE_AUDIO)
                    rememberChoice(langOf(f), null)
                }
            }
        }

        val textGroups = groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val anySub = textGroups.any { it.isSelected }
        val subs = mutableListOf<TrackChoice>()
        subs += TrackChoice("Kapalı", "Altyazı gösterme", !anySub) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            rememberChoice(null, "off")
            refreshTrackMenu()
        }
        textGroups.forEachIndexed { gi, g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val name = languageName(f.language)
                val label = f.label?.takeIf { it.isNotBlank() }
                val title = name ?: label ?: "Altyazı ${gi + 1}"
                val mime = if (f.sampleMimeType == "application/x-media3-cues") f.codecs else f.sampleMimeType
                val sub = listOfNotNull(label?.takeIf { it != title }, codecName(mime)).joinToString(" · ")
                subs += TrackChoice(title, sub, g.isTrackSelected(i)) {
                    select(g, i, C.TRACK_TYPE_TEXT)
                    rememberChoice(null, langOf(f))
                }
            }
        }

        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (cur != null && isEpisode(cur)) {
            actions += "İntroyu geç (+${store.introSkipSec} sn)" to { closePanel(); skipIntro() }
            if (hasNext()) actions += "Sonraki bölüm" to { closePanel(); goNext() }
        }

        return TrackMenuData(
            header = cur?.let { c -> listOfNotNull(c.meta?.title?.takeIf { it != c.title }, c.title).joinToString(" · ") }.orEmpty(),
            audio = audio,
            subs = subs,
            size = store.subtitleSize,
            onSize = { size ->
                store.subtitleSize = size
                applySubtitleStyle()
                refreshTrackMenu()
            },
            rememberOn = seriesId?.let { store.seriesTracks(it) != null },
            onRemember = { on ->
                if (seriesId != null) {
                    if (on) {
                        var a: String? = null
                        var t: String? = "off"
                        for (g in p.currentTracks.groups) for (i in 0 until g.length) {
                            if (!g.isTrackSelected(i)) continue
                            val f = g.getTrackFormat(i)
                            if (g.type == C.TRACK_TYPE_AUDIO) a = langOf(f)
                            if (g.type == C.TRACK_TYPE_TEXT) t = langOf(f) ?: t
                        }
                        store.setSeriesTracks(seriesId, a, t)
                        toast("Bu dizinin sonraki bölümleri aynı ses ve altyazıyla açılacak")
                    } else {
                        store.clearSeriesTracks(seriesId)
                    }
                    refreshTrackMenu()
                }
            },
            actions = actions,
            sleepMinutes = if (Graph.sleepAt > 0) Graph.sleepMinutes else 0,
            sleepLeftMin = Graph.sleepAt.takeIf { it > 0 }?.let { ((it - System.currentTimeMillis()) / 60_000 + 1).toInt() },
            onSleep = { m ->
                Graph.sleepMinutes = m
                Graph.sleepAt = if (m == 0) 0 else System.currentTimeMillis() + m * 60_000L
                sleepWarned = false
                toast(if (m == 0) "Uyku zamanlayıcısı kapatıldı" else "Yayın $m dakika sonra kapanacak")
                refreshTrackMenu()
            },
        )
    }

    // ---------------- Hata teşhisi ----------------

    private class Diag(val title: String, val message: String, val retryable: Boolean, val detail: String)

    /** Sunucunun bu adreste gerçekte ne gönderdiğine bakar ve anlaşılır bir hata ekranı gösterir. */
    private fun diagnoseAndShow(error: PlaybackException, item: PlayItem, positionMs: Long) {
        if (ui.panel is OverlayPanel.Error) return
        val ioError = error.errorCode in 2000..2999
        val attempts = retries
        lifecycleScope.launch {
            val diag = withContext(Dispatchers.IO) {
                try {
                    probeUrl(item.url, ioError)
                } catch (e: Exception) {
                    Diag(
                        "Sunucuya ulaşılamadı",
                        "Sağlayıcının sunucusu şu an yanıt vermiyor (${e.friendly()}). İnternet bağlantınızı kontrol edip tekrar deneyin.",
                        true,
                        "bağlantı yok",
                    )
                }
            }
            if (isFinishing || isDestroyed) return@launch
            showErrorPanel(error, diag, item, positionMs, attempts)
        }
    }

    /** Sunucu dosyanın ortasından okumaya (sarma için gerekli) izin veriyor mu? */
    private fun probeRange(url: String, total: Long): Pair<String, String> {
        val start = if (total > 20_000_000) total / 2 else 5_000_000L
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Range", "bytes=$start-${start + 4095}")
            .build()
        Graph.repo.http.newCall(req).execute().use { r ->
            return when {
                r.code == 206 ->
                    ("Sunucu dosyayı sorunsuz veriyor; oynatma sırasında bağlantı geçici olarak kesilmiş. " +
                        "Genelde bir kez daha denemek yeter.") to "Range destekli (206)"
                r.code == 200 ->
                    ("Sağlayıcının sunucusu bu dosyada ileri-geri sarmayı tam desteklemiyor; sarma ve intro atlama " +
                        "bağlantıyı koparabiliyor. Tekrar denemek çoğu zaman yeter; olmazsa VLC ile açın.") to "HTTP 200 (Range yok)"
                r.code == 401 || r.code == 403 ->
                    ("Sunucu bağlantıyı reddetti. Aynı anda izleme sınırı dolmuş olabilir; biraz bekleyip tekrar deneyin.") to "Range HTTP ${r.code}"
                else ->
                    ("Sunucu dosyanın ortasından okuma isteğine hata verdi; bağlantı sağlayıcı tarafında kesiliyor olabilir.") to "Range HTTP ${r.code}"
            }
        }
    }

    private fun probeUrl(url: String, ioError: Boolean): Diag {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Range", "bytes=0-4095")
            .build()
        Graph.repo.http.newCall(req).execute().use { r ->
            val code = r.code
            when {
                code == 401 || code == 403 -> return Diag(
                    "Sunucu erişimi reddetti",
                    "Bu genellikle aynı anda izleme sınırı dolduğunda (başka bir cihazda yayın açıkken) ya da abonelikte bir sorun olduğunda olur. Diğer cihazı kapatıp tekrar deneyin.",
                    false, "HTTP $code",
                )
                code == 404 -> return Diag(
                    "İçerik sunucuda bulunamadı",
                    "Sağlayıcı bu içeriği kaldırmış ya da taşımış olabilir.",
                    false, "HTTP 404",
                )
                code == 429 || code == 509 -> return Diag(
                    "Sunucu şu an meşgul",
                    "Sunucu çok fazla bağlantı olduğunu bildirdi. Birkaç dakika sonra tekrar deneyin.",
                    true, "HTTP $code",
                )
                code >= 400 -> return Diag("Sunucu hata verdi", "Sağlayıcının sunucusu bu içerik için hata döndürdü.", true, "HTTP $code")
            }
            val ctype = r.header("Content-Type").orEmpty()
            val total = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                ?: r.header("Content-Length")?.toLongOrNull() ?: -1L
            val head = ByteArray(4096)
            var n = 0
            r.body?.byteStream()?.use { input ->
                while (n < head.size) {
                    val read = input.read(head, n, head.size - n)
                    if (read < 0) break
                    n += read
                }
            }
            val b = head.copyOf(n)

            fun startsWith(vararg sig: Int, offset: Int = 0): Boolean =
                b.size >= offset + sig.size && sig.indices.all { (b[offset + it].toInt() and 0xFF) == sig[it] }

            val format = when {
                startsWith(0x1A, 0x45, 0xDF, 0xA3) -> "MKV" to true
                startsWith(0x66, 0x74, 0x79, 0x70, offset = 4) -> "MP4" to true
                startsWith(0x52, 0x49, 0x46, 0x46) && startsWith(0x41, 0x56, 0x49, offset = 8) -> "AVI" to true
                b.isNotEmpty() && (b[0].toInt() and 0xFF) == 0x47 && (b.size < 189 || (b[188].toInt() and 0xFF) == 0x47) -> "MPEG-TS" to true
                startsWith(0x46, 0x4C, 0x56) -> "FLV" to true
                startsWith(0x00, 0x00, 0x01, 0xBA) -> "MPEG-PS" to true
                startsWith(0x30, 0x26, 0xB2, 0x75) -> "WMV/ASF" to false
                startsWith(0x2E, 0x52, 0x4D, 0x46) -> "RealMedia" to false
                else -> null
            }
            if (format != null) {
                if (format.second && ioError) {
                    val (msg, rangeInfo) = probeRange(url, total)
                    return Diag("Sunucuyla bağlantı koptu", msg, true, "${format.first} · $rangeInfo")
                }
                return if (format.second) {
                    Diag(
                        "Dosya açılamadı",
                        "Dosya ${format.first} türünde; bu tür destekleniyor ama içerik açılamadı. Dosya bozuk ya da yarım yüklenmiş olabilir. VLC'de açmayı deneyin.",
                        false, format.first,
                    )
                } else {
                    Diag(
                        "Bu dosya türü desteklenmiyor",
                        "Dosya ${format.first} türünde. Uygulamanın oynatıcısı bu eski türü açamıyor; VLC'de açabilirsiniz.",
                        false, format.first,
                    )
                }
            }

            val printable = b.count { val c = it.toInt() and 0xFF; c == 9 || c == 10 || c == 13 || c in 32..126 || c >= 0xC0 }
            val looksText = ctype.startsWith("text") || ctype.contains("json") || ctype.contains("html") ||
                (b.isNotEmpty() && printable > b.size * 0.9)
            if (looksText) {
                val snippet = String(b, Charsets.UTF_8)
                    .replace(Regex("<[^>]*>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(160)
                return Diag(
                    "Sunucu video göndermedi",
                    if (snippet.isBlank()) "Sunucu boş bir yanıt gönderdi. Bağlantı sınırı dolmuş ya da dosya sunucuda eksik olabilir."
                    else "Sunucunun yanıtı: \"$snippet\"\nBu genellikle bağlantı sınırının dolduğu ya da dosyanın sunucuda olmadığı anlamına gelir.",
                    true, "yazı yanıtı · ${ctype.ifBlank { "tür yok" }}",
                )
            }
            if (total in 0L..20_000L) {
                return Diag(
                    "Sunucu video göndermedi",
                    "Sunucu yalnızca $total baytlık bir yanıt gönderdi. Bağlantı sınırı dolmuş ya da dosya sunucuda eksik olabilir.",
                    true, "$total bayt",
                )
            }
            return Diag(
                "Dosya türü tanınamadı",
                "Sunucunun gönderdiği dosya tanınamadı. VLC'de açmayı deneyin.",
                false, ctype.ifBlank { "tür yok" },
            )
        }
    }

    private fun showErrorPanel(error: PlaybackException, diag: Diag, item: PlayItem, positionMs: Long, attempts: Int) {
        errorItem = item
        errorPos = positionMs
        val host = runCatching { Uri.parse(item.url).host }.getOrNull()
        val tech = listOfNotNull(error.errorCodeName.removePrefix("ERROR_CODE_"), diag.detail, host).joinToString(" · ")
        player?.pause()
        openPanel(
            OverlayPanel.Error(
                ErrorInfo(
                    title = diag.title,
                    message = diag.message,
                    attempts = attempts,
                    positionMs = positionMs,
                    durationMs = player?.duration?.takeIf { it > 0 } ?: 0L,
                    tech = tech,
                    autoRetry = diag.retryable,
                    isLive = item.isLive,
                    itemTitle = item.meta?.title ?: item.title,
                    itemSubtitle = if (item.meta?.title != null && item.meta.title != item.title) item.title else item.subtitle,
                )
            )
        )
    }

    /** İçeriği VLC'de (yoksa başka bir video oynatıcıda) açar. */
    private fun openExternal(item: PlayItem) {
        val uri = Uri.parse(item.url)
        val vlc = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "video/*")
            .setPackage("org.videolan.vlc")
            .putExtra("title", item.title)
        try {
            startActivity(vlc)
            return
        } catch (e: ActivityNotFoundException) {
            // VLC yok: sistemdeki başka bir oynatıcıyı dene
        }
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*"), "Şununla aç"))
        } catch (e: ActivityNotFoundException) {
            toast("VLC bulunamadı. Google Play'den \"VLC for Android\" uygulamasını kurun.")
        }
    }

    /** Canlı yayında listedeki önceki/sonraki kanala geç. */
    private fun zap(delta: Int) {
        val n = PlaybackQueue.items.size
        if (n <= 1) return
        savePosition()
        PlaybackQueue.index = ((PlaybackQueue.index + delta) % n + n) % n
        playCurrent()
    }

    private fun showInfo(item: PlayItem) {
        infoView.text = if (item.subtitle.isNullOrBlank()) item.title else "${item.subtitle}   ${item.title}"
        infoView.visibility = View.VISIBLE
        handler.removeCallbacks(hideInfo)
        handler.postDelayed(hideInfo, 3_500)
    }

    /** Altyazı: arka plansız beyaz yazı, okunabilirlik için ince siyah kenarlık. */
    private fun applySubtitleStyle() {
        val sv = subtitleOverlay
        sv.setApplyEmbeddedStyles(false)     // dosyanın kendi renk/arka plan ayarlarını yok say
        sv.setApplyEmbeddedFontSizes(false)  // boyutu ayarlardaki seçim belirlesin
        sv.setStyle(
            CaptionStyleCompat(
                Color.WHITE,                         // yazı
                Color.TRANSPARENT,                   // arka plan
                Color.TRANSPARENT,                   // pencere
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                Color.BLACK,                         // kenarlık
                Typeface.create("sans-serif-medium", Typeface.NORMAL),
            )
        )
        val fraction = when (Graph.store.subtitleSize) {
            "s" -> 0.045f
            "l" -> 0.064f
            "xl" -> 0.075f
            else -> SubtitleView.DEFAULT_TEXT_SIZE_FRACTION
        }
        sv.setFractionalTextSize(fraction)
        sv.setBottomPaddingFraction(0.07f)
        bitmapSubtitleScale = fraction / SubtitleView.DEFAULT_TEXT_SIZE_FRACTION
    }

    /** Resim altyazılar (PGS/VobSub/DVB) için büyütme oranı: Ayarlar'daki boyutla aynı oranda. */
    private var bitmapSubtitleScale = 1f

    /** Resim altyazıyı alt-orta noktası sabit kalacak şekilde ölçekler. */
    private fun scaleBitmapCue(c: Cue, f: Float): Cue {
        if (c.bitmap == null || f == 1f) return c
        val b = c.buildUpon()
        if (c.size != Cue.DIMEN_UNSET) {
            val newSize = (c.size * f).coerceAtMost(1f)
            b.setSize(newSize)
            if (c.position != Cue.DIMEN_UNSET && c.positionAnchor == Cue.ANCHOR_TYPE_START) {
                b.setPosition((c.position - (newSize - c.size) / 2f).coerceIn(0f, 1f - newSize))
            }
        }
        if (c.bitmapHeight != Cue.DIMEN_UNSET) {
            val newHeight = (c.bitmapHeight * f).coerceAtMost(1f)
            b.setBitmapHeight(newHeight)
            if (c.line != Cue.DIMEN_UNSET && c.lineType == Cue.LINE_TYPE_FRACTION &&
                c.lineAnchor == Cue.ANCHOR_TYPE_START
            ) {
                b.setLine((c.line - (newHeight - c.bitmapHeight)).coerceIn(0f, 1f - newHeight), Cue.LINE_TYPE_FRACTION)
            }
        }
        return b.build()
    }

    /** Ayarlardaki altyazı ve ses dili tercihlerini oynatıcıya uygular. */
    private fun trackPreferences(base: TrackSelectionParameters): TrackSelectionParameters {
        val store = Graph.store
        val b = base.buildUpon()
        if (store.subtitleMode == "off") {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            val langs = mutableListOf<String>()
            store.lastSubtitleLang?.let { langs += it }
            langs += "tr"
            if (store.subtitleMode == "tr_en") langs += "en"
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setPreferredTextLanguages(*langs.distinct().toTypedArray())
        }
        if (store.audioMode == "tr") b.setPreferredAudioLanguages("tr") else b.setPreferredAudioLanguages()
        // Bu dizi için "hep bu seçimi kullan" açıksa kayıtlı seçim her şeyin önüne geçer
        val m = current?.meta
        val saved = if (m?.kind == "series") store.seriesTracks(m.id) else null
        if (saved != null) {
            saved.first?.let { b.setPreferredAudioLanguages(it) }
            when (val sub = saved.second) {
                null -> Unit
                "off" -> b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                else -> b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setPreferredTextLanguages(sub)
            }
        }
        return b.build()
    }

    private fun showStats() {
        statsView.text = statsText()
        statsView.visibility = View.VISIBLE
        handler.removeCallbacks(refreshStats)
        handler.postDelayed(refreshStats, 1_000)
    }

    private fun hideStats() {
        handler.removeCallbacks(refreshStats)
        statsView.visibility = View.GONE
    }

    private fun statsText(): String {
        val p = player ?: return ""
        val lines = mutableListOf<String>()

        val v = p.videoFormat
        if (v != null) {
            val parts = mutableListOf<String>()
            if (v.width > 0 && v.height > 0) parts += "${v.width}×${v.height} (${qualityLabel(v.width, v.height)})"
            codecName(v.sampleMimeType)?.let { parts += it }
            if (v.frameRate > 0) parts += "${v.frameRate.roundToInt()} fps"
            bitrateOf(v)?.let { parts += it }
            lines += "Görüntü: " + parts.joinToString(" · ")
        } else {
            lines += "Görüntü: bilgi yok"
        }

        val a = p.audioFormat
        if (a != null) {
            val parts = mutableListOf<String>()
            codecName(a.sampleMimeType)?.let { parts += it }
            channelsLabel(a.channelCount)?.let { parts += it }
            languageName(a.language)?.let { parts += it }
            lines += "Ses: " + parts.joinToString(" · ")
        }

        val textGroups = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        var selected: String? = null
        val available = mutableListOf<String>()
        for (g in textGroups) {
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                val name = languageName(f.language) ?: "Bilinmiyor"
                available += name
                if (g.isTrackSelected(i)) {
                    // Media3, altyazıyı ayrıştırınca türü "x-media3-cues" yapar; asıl tür "codecs" alanında kalır
                    val mime = if (f.sampleMimeType == "application/x-media3-cues") f.codecs else f.sampleMimeType
                    val type = codecName(mime)
                    selected = if (type != null) "$name ($type)" else name
                }
            }
        }
        lines += if (available.isEmpty()) {
            "Altyazı: dosyada yok"
        } else {
            "Altyazı: ${selected ?: "Kapalı"}  (mevcut: ${available.distinct().joinToString(", ")})"
        }

        if (current?.isLive == false) lines += "Ses ve altyazı seçimi: kontroller kapalıyken ▼ (aşağı) tuşu"
        bandwidthMeter?.bitrateEstimate?.takeIf { it > 0 }?.let {
            lines += "Bağlantı hızı: " + String.format(Locale.US, "%.1f Mbps", it / 1_000_000.0)
        }
        return lines.joinToString("\n")
    }

    private fun qualityLabel(w: Int, h: Int): String = when {
        w >= 3800 || h >= 2100 -> "4K"
        w >= 1900 || h >= 1060 -> "Full HD"
        w >= 1270 || h >= 700 -> "HD"
        else -> "SD"
    }

    private fun bitrateOf(f: Format): String? {
        val br = listOf(f.bitrate, f.averageBitrate, f.peakBitrate).firstOrNull { it > 0 } ?: return null
        return String.format(Locale.US, "%.1f Mbps", br / 1_000_000.0)
    }

    private fun channelsLabel(count: Int): String? = when {
        count <= 0 -> null
        count == 1 -> "Mono"
        count == 2 -> "Stereo"
        count == 6 -> "5.1"
        count == 8 -> "7.1"
        else -> "$count kanal"
    }

    private fun codecName(mime: String?): String? = when (mime) {
        null -> null
        "video/avc" -> "H.264"
        "video/hevc" -> "H.265 (HEVC)"
        "video/av01" -> "AV1"
        "video/x-vnd.on2.vp9" -> "VP9"
        "video/mpeg2" -> "MPEG-2"
        "audio/mp4a-latm" -> "AAC"
        "audio/ac3" -> "Dolby Digital (AC3)"
        "audio/eac3" -> "Dolby Digital Plus (E-AC3)"
        "audio/eac3-joc" -> "Dolby Atmos (E-AC3)"
        "audio/vnd.dts", "audio/vnd.dts.hd" -> "DTS"
        "audio/mpeg" -> "MP3"
        "audio/opus" -> "Opus"
        "audio/flac" -> "FLAC"
        "application/x-subrip" -> "SRT"
        "text/x-ssa" -> "ASS/SSA"
        "text/vtt" -> "WebVTT"
        "application/ttml+xml" -> "TTML"
        "application/x-quicktime-tx3g" -> "TX3G"
        "application/pgs" -> "PGS, resim"
        "application/vobsub" -> "VobSub, resim"
        "application/dvbsubs" -> "DVB, resim"
        "application/cea-608", "application/cea-708" -> "CEA"
        "application/x-media3-cues" -> "metin"
        else -> mime.substringAfter('/')
    }

    private fun languageName(code: String?): String? {
        if (code.isNullOrBlank() || code == "und") return null
        val name = Locale.forLanguageTag(code).getDisplayLanguage(Locale.forLanguageTag("tr"))
        return name.ifBlank { code }.replaceFirstChar { it.uppercase(Locale.forLanguageTag("tr")) }
    }

    private fun savePosition() {
        val p = player ?: return
        val item = current ?: return
        val key = item.resumeKey ?: return
        if (item.isLive) return
        val duration = p.duration
        val pos = p.currentPosition
        val finished = duration > 0 && pos > duration - 60_000
        when {
            finished -> {
                Graph.store.savePosition(key, 0)
                onFinished(item)
            }
            pos > 10_000 -> {
                Graph.store.savePosition(key, pos)
                recordHistory(item, pos, duration)
            }
        }
    }

    private fun historyKey(m: WatchMeta, accountId: String) = "${m.kind}:$accountId:${m.id}"

    /** "İzlemeye devam et" kaydını günceller. */
    private fun recordHistory(item: PlayItem, positionMs: Long, durationMs: Long) {
        val m = item.meta ?: return
        val acc = Graph.repo.account?.id ?: return
        val key = historyKey(m, acc)
        val old = Graph.store.history.value.firstOrNull { it.key == key }
        val dur = when {
            durationMs > 0 -> durationMs
            old != null && old.episodeId == m.episodeId -> old.durationMs
            else -> 0L
        }
        Graph.store.upsertHistory(
            HistoryEntry(
                key = key,
                accountId = acc,
                kind = m.kind,
                id = m.id,
                title = m.title,
                image = m.image,
                wideImage = m.wideImage,
                episodeId = m.episodeId,
                season = m.season,
                episode = m.episode,
                episodeTitle = m.episodeTitle,
                url = item.url,
                resumeKey = item.resumeKey ?: key,
                positionMs = positionMs,
                durationMs = dur,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    /** Film/bölüm bitti: film listeden çıkar; dizide sonraki bölüm varsa o gösterilir. */
    private fun onFinished(item: PlayItem) {
        val m = item.meta ?: return
        val acc = Graph.repo.account?.id ?: return
        val next = PlaybackQueue.items.getOrNull(PlaybackQueue.index + 1)
        if (m.kind == "series" && next?.meta != null && current == item) {
            recordHistory(next, 0, 0)
        } else {
            Graph.store.removeHistory(historyKey(m, acc))
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun formatMs(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }
}
