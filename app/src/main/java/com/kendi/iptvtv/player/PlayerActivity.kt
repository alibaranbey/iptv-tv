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
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.USER_AGENT

/** Oynatılacak tek bir öğe (kanal, film veya bölüm). */
data class PlayItem(
    val title: String,
    val url: String,
    val isLive: Boolean,
    val resumeKey: String? = null,
    val subtitle: String? = null,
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
        root.addView(playerView)
        root.addView(infoView)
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
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(30_000)
        val mediaSourceFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(this, httpFactory))
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)

        val p = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
        p.addListener(listener)
        playerView.player = p
        player = p
        playCurrent()
    }

    private fun releasePlayer() {
        handler.removeCallbacksAndMessages(null)
        player?.let {
            it.removeListener(listener)
            it.release()
        }
        player = null
        if (::playerView.isInitialized) playerView.player = null
    }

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
        if (!item.isLive && item.resumeKey != null) {
            startPos = Graph.store.position(item.resumeKey)
            if (startPos > 5_000) toast("Kaldığınız yerden devam ediliyor (${formatMs(startPos)})")
        }

        p.setMediaItem(builder.build(), startPos)
        p.prepare()
        p.playWhenReady = true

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
            if (retries < 3) {
                retries++
                handler.postDelayed({
                    player?.let {
                        if (item.isLive) it.seekToDefaultPosition()
                        it.prepare()
                    }
                }, 1_500L * retries)
                return
            }
            toast("Oynatılamadı: ${error.errorCodeName}")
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
            if (PlaybackQueue.index < PlaybackQueue.items.lastIndex) {
                PlaybackQueue.index++
                playCurrent()
            } else {
                finish()
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val item = current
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

    private fun savePosition() {
        val p = player ?: return
        val item = current ?: return
        val key = item.resumeKey ?: return
        if (item.isLive) return
        val duration = p.duration
        val pos = p.currentPosition
        when {
            duration > 0 && pos > duration - 60_000 -> Graph.store.savePosition(key, 0)
            pos > 10_000 -> Graph.store.savePosition(key, pos)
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
