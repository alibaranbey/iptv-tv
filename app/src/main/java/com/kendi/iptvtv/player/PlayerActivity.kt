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
import android.app.AlertDialog
import androidx.activity.ComponentActivity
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
            setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
                if (visibility == View.VISIBLE) showStats() else hideStats()
            })
        }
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
            ).apply { setMargins(48, 40, 48, 0) }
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
        val loadControl = DefaultLoadControl.Builder()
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
        showInfo(item)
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
        val item = current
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
                    showTrackDialog(); return true
                }
                // Dizi/filmde kontroller kapalıyken aşağı tuşu ses ve altyazı menüsünü açar
                KeyEvent.KEYCODE_DPAD_DOWN -> if (!item.isLive && !playerView.isControllerFullyVisible) {
                    showTrackDialog(); return true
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

    /** Ses dili ve altyazı seçimi için büyük, kumandayla kolay kullanılan menü. */
    private fun showTrackDialog() {
        val p = player ?: return
        val labels = mutableListOf<String>()
        val actions = mutableListOf<(() -> Unit)?>()

        fun add(label: String, action: (() -> Unit)?) {
            labels += label
            actions += action
        }

        fun select(group: Tracks.Group, index: Int, type: Int) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(type, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                .build()
        }

        val groups = p.currentTracks.groups

        val cur = current
        if (cur != null && isEpisode(cur)) {
            add("BÖLÜM", null)
            add("     İntroyu geç (+${Graph.store.introSkipSec} sn)") { skipIntro() }
            if (hasNext()) add("     Sonraki bölüme geç") { goNext() }
        }

        // ---- Ses ----
        val audio = groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        add("SES DİLİ", null)
        var audioCount = 0
        audio.forEachIndexed { gi, g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val parts = mutableListOf<String>()
                parts += f.label?.takeIf { it.isNotBlank() } ?: languageName(f.language) ?: "Ses ${gi + 1}"
                languageName(f.language)?.let { if (it != parts[0]) parts += it }
                codecName(f.sampleMimeType)?.let { parts += it }
                channelsLabel(f.channelCount)?.let { parts += it }
                val mark = if (g.isTrackSelected(i)) "✓  " else "     "
                add(mark + parts.joinToString(" · ")) { select(g, i, C.TRACK_TYPE_AUDIO) }
                audioCount++
            }
        }
        if (audioCount == 0) add("     Bu içerikte ses seçeneği yok", null)

        // ---- Altyazı ----
        val text = groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val anySubSelected = text.any { it.isSelected }
        add("ALTYAZI", null)
        add((if (!anySubSelected) "✓  " else "     ") + "Kapalı") {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        }
        var textCount = 0
        text.forEachIndexed { gi, g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val name = languageName(f.language)
                val label = f.label?.takeIf { it.isNotBlank() }
                val title = when {
                    name != null && label != null && label != name -> "$name ($label)"
                    name != null -> name
                    label != null -> label
                    else -> "Altyazı ${gi + 1}"
                }
                val mark = if (g.isTrackSelected(i)) "✓  " else "     "
                add(mark + title) { select(g, i, C.TRACK_TYPE_TEXT) }
                textCount++
            }
        }
        if (textCount == 0) add("     Bu içerikte altyazı yok", null)

        trackDialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Ses ve Altyazı")
            .setItems(labels.toTypedArray()) { dialog, which ->
                val action = actions[which]
                dialog.dismiss()
                if (action != null) {
                    action()
                    Toast.makeText(this, labels[which].trim().removePrefix("✓").trim() + " seçildi", Toast.LENGTH_SHORT).show()
                } else {
                    // Başlık satırına basıldıysa menüyü yeniden aç
                    handler.post { showTrackDialog() }
                }
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    // ---------------- Hata teşhisi ----------------

    private var errorDialog: AlertDialog? = null
    private var trackDialog: AlertDialog? = null

    /** Sunucunun bu adreste gerçekte ne gönderdiğine bakar ve anlaşılır bir mesaj gösterir. */
    private fun diagnoseAndShow(error: PlaybackException, item: PlayItem, positionMs: Long) {
        if (errorDialog?.isShowing == true) return
        val ioError = error.errorCode in 2000..2999
        lifecycleScope.launch {
            val diagnosis = withContext(Dispatchers.IO) {
                try {
                    probeUrl(item.url, ioError)
                } catch (e: Exception) {
                    "Sunucuya ulaşılamadı: ${e.friendly()}"
                }
            }
            if (isFinishing || isDestroyed) return@launch
            showErrorDialog(error, diagnosis, item, positionMs)
        }
    }

    /** Sunucu dosyanın ortasından okumaya (sarma için gerekli) izin veriyor mu? */
    private fun probeRange(url: String, total: Long): String {
        val start = if (total > 20_000_000) total / 2 else 5_000_000L
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Range", "bytes=$start-${start + 4095}")
            .build()
        Graph.repo.http.newCall(req).execute().use { r ->
            return when {
                r.code == 206 ->
                    "Sunucu dosyayı sorunsuz veriyor; oynatma sırasında bağlantı geçici olarak kesilmiş. " +
                        "\"Tekrar dene\" ile kaldığınız yerden devam edebilirsiniz."
                r.code == 200 ->
                    "Sunucu bu dosyada ortadan okumayı desteklemiyor. Bu yüzden ileri/geri sarma ve " +
                        "intro atlama bağlantıyı koparabiliyor. Baştan izlemek sorun çıkarmaz; " +
                        "sarmanız gerekirse VLC'de açmayı deneyin."
                r.code == 401 || r.code == 403 ->
                    "Sunucu bağlantıyı reddetti (HTTP ${r.code}). Aynı anda izleme sınırı dolmuş olabilir; " +
                        "biraz bekleyip \"Tekrar dene\"ye basın."
                else ->
                    "Sunucu dosyanın ortasından okuma isteğine hata verdi (HTTP ${r.code}). " +
                        "Bağlantı sağlayıcı tarafında kesiliyor olabilir."
            }
        }
    }

    private fun probeUrl(url: String, ioError: Boolean): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Range", "bytes=0-4095")
            .build()
        Graph.repo.http.newCall(req).execute().use { r ->
            val code = r.code
            when {
                code == 401 || code == 403 ->
                    return "Sunucu erişimi reddetti (HTTP $code). Bu genellikle aynı anda izleme sınırı dolduğunda " +
                        "(başka bir cihazda yayın açıkken) ya da abonelikte bir sorun olduğunda olur."
                code == 404 -> return "Dosya sunucuda bulunamadı (HTTP 404). Sağlayıcı bu içeriği kaldırmış olabilir."
                code == 429 || code == 509 -> return "Sunucu çok fazla istek/bağlantı olduğunu bildirdi (HTTP $code). Birkaç dakika sonra deneyin."
                code >= 400 -> return "Sunucu hata döndürdü (HTTP $code)."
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
                startsWith(0x1A, 0x45, 0xDF, 0xA3) -> "MKV/WebM" to true
                startsWith(0x66, 0x74, 0x79, 0x70, offset = 4) -> "MP4" to true
                startsWith(0x52, 0x49, 0x46, 0x46) && startsWith(0x41, 0x56, 0x49, offset = 8) -> "AVI" to true
                b.isNotEmpty() && (b[0].toInt() and 0xFF) == 0x47 && (b.size < 189 || (b[188].toInt() and 0xFF) == 0x47) -> "MPEG-TS" to true
                startsWith(0x46, 0x4C, 0x56) -> "FLV" to true
                startsWith(0x00, 0x00, 0x01, 0xBA) -> "MPEG-PS (VOB/MPG)" to true
                startsWith(0x30, 0x26, 0xB2, 0x75) -> "WMV/ASF" to false
                startsWith(0x2E, 0x52, 0x4D, 0x46) -> "RealMedia (RM/RMVB)" to false
                else -> null
            }
            if (format != null) {
                if (format.second && ioError) {
                    // Dosya sağlam görünüyor; sorun bağlantıda. Sarma desteğini de kontrol et.
                    return "Bağlantı hatası: oynatıcı veriyi indirirken sunucuyla bağlantı kesildi.\n\n" +
                        probeRange(url, total)
                }
                return if (format.second) {
                    "Dosya ${format.first} türünde; bu tür destekleniyor ama içerik açılamadı. " +
                        "Dosya bozuk ya da yarım yüklenmiş olabilir. VLC'de açmayı deneyin."
                } else {
                    "Dosya ${format.first} türünde. Uygulamanın oynatıcısı bu eski türü desteklemiyor; VLC'de açabilirsiniz."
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
                    .take(180)
                return if (snippet.isBlank()) {
                    "Sunucu video yerine boş bir yanıt gönderdi. Bağlantı sınırı dolmuş ya da dosya sunucuda eksik olabilir."
                } else {
                    "Sunucu video yerine şu yazıyı gönderdi:\n\"$snippet\"\n\n" +
                        "Bu genellikle bağlantı sınırının dolduğu, hesabın askıya alındığı ya da dosyanın sunucuda olmadığı anlamına gelir."
                }
            }
            if (total in 0L..20_000L) {
                return "Sunucu yalnızca $total baytlık bir yanıt gönderdi; bu bir video değil. " +
                    "Bağlantı sınırı dolmuş ya da dosya sunucuda eksik olabilir."
            }
            return "Dosyanın türü tanınamadı (sunucunun bildirdiği tür: ${ctype.ifBlank { "yok" }}). VLC'de açmayı deneyin."
        }
    }

    private fun showErrorDialog(error: PlaybackException, diagnosis: String, item: PlayItem, positionMs: Long) {
        trackDialog?.dismiss()
        trackDialog = null
        errorDialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Oynatılamadı")
            .setMessage("$diagnosis\n\nHata kodu: ${error.errorCodeName}")
            .setPositiveButton("VLC'de aç") { _, _ -> openExternal(item) }
            .setNeutralButton("Tekrar dene") { _, _ ->
                retries = 0
                if (!item.isLive && positionMs > 0) resumeOverrideMs = positionMs
                playCurrent()
            }
            .setNegativeButton("Kapat") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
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
        if (store.audioMode == "tr") b.setPreferredAudioLanguages("tr")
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
