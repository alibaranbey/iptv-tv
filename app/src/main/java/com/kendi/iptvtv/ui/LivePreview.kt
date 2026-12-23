package com.kendi.iptvtv.ui

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.LiveChannel
import com.kendi.iptvtv.data.USER_AGENT
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

/** Oynatıcıyı tutan küçük kap: ekran duraklarken (tam ekrana geçerken) hemen kapatılabilsin diye. */
private class PreviewHolder {
    var player: ExoPlayer? = null
    fun release() {
        player?.release()
        player = null
    }
}

/**
 * Seçili kanalın sessiz, küçük canlı önizlemesi.
 * Kanal üzerinde bir süre durulunca başlar; ekran arka plana geçince (tam ekran oynatıcı açılınca)
 * sağlayıcıdaki bağlantı hemen bırakılır, böylece "aynı anda tek bağlantı" sınırına takılmaz.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun LivePreview(channel: LiveChannel?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val holder = remember { PreviewHolder() }
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var resumed by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    val enabled = Graph.store.livePreview

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    holder.release()           // hemen: yeni ekran bağlanmadan önce
                    player = null
                    playing = false
                    resumed = false
                }
                Lifecycle.Event.ON_RESUME -> resumed = true
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            holder.release()
        }
    }

    LaunchedEffect(channel?.id, resumed, enabled) {
        holder.release()
        player = null
        playing = false
        val ch = channel ?: return@LaunchedEffect
        if (!resumed || !enabled) return@LaunchedEffect
        delay(1_000)   // hızlı gezinirken her kanala bağlanmamak için
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
        val p = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .build()
        p.volume = 0f
        val item = MediaItem.Builder().setUri(ch.url)
        if (ch.url.substringBefore('?').endsWith(".m3u8", true)) item.setMimeType(MimeTypes.APPLICATION_M3U8)
        p.setMediaItem(item.build())
        p.addListener(object : androidx.media3.common.Player.Listener {
            override fun onRenderedFirstFrame() {
                playing = true
            }
        })
        p.prepare()
        p.playWhenReady = true
        holder.player = p
        player = p
        try {
            awaitCancellation()
        } finally {
            if (holder.player === p) holder.release()
        }
    }

    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF1A2333)),
    ) {
        if (channel != null && !playing) {
            AsyncImage(
                model = channel.logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(width = 140.dp, height = 80.dp),
            )
        }
        val p = player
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
                modifier = Modifier.fillMaxSize(),
            )
        }
        Row(
            Modifier
                .padding(10.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x99000000))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(LiveRed))
            Text("CANLI", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        if (enabled && channel != null) {
            Text(
                if (playing) "Önizleme · ses kapalı" else "Önizleme hazırlanıyor…",
                fontSize = 11.sp,
                color = Color(0xFFD7DEEA),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0x88000000))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

val LiveRed = Color(0xFFFF4D4F)
val FocusBlue = Color(0xFF2563EB)
