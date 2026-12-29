package com.kendi.iptvtv.ui

import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.HistoryEntry
import com.kendi.iptvtv.data.Series
import com.kendi.iptvtv.player.PlayItem
import com.kendi.iptvtv.player.WatchMeta
import com.kendi.iptvtv.player.play
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Ana sayfadaki "İzlemeye devam et" satırı. Boşsa hiç görünmez. */
@Composable
fun ContinueWatchingRow(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = Graph.store
    val repo = Graph.repo
    val scope = rememberCoroutineScope()
    val all by store.history.collectAsState()
    val accountId = repo.account?.id ?: return
    val entries = all.filter { it.accountId == accountId }
    if (entries.isEmpty()) return

    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }

    fun remove(e: HistoryEntry) {
        store.removeHistory(e.key)
        Toast.makeText(context, "\"${e.title}\" listeden kaldırıldı", Toast.LENGTH_SHORT).show()
    }

    fun resume(e: HistoryEntry) {
        if (busy) return
        if (e.kind == "movie") {
            context.play(
                listOf(
                    PlayItem(
                        e.title, e.url, isLive = false, resumeKey = e.resumeKey,
                        meta = WatchMeta("movie", e.id, e.title, e.image, wideImage = e.wideImage),
                    )
                ),
                0,
            )
            return
        }
        // Dizi: sezonun bölümlerini yükle ki "sonraki bölüm" de çalışsın
        busy = true
        scope.launch {
            try {
                val series = Series(e.id, e.title, e.image, "", null, null)
                val info = repo.seriesInfo(series)
                val eps = allEpisodes(info)
                val index = eps.indexOfFirst { it.id == e.episodeId }
                if (index >= 0) {
                    context.play(episodePlayItems(accountId, series, eps), index)
                } else {
                    // Bölüm listesi alınamadıysa yalnızca kayıtlı bölümü oynat
                    context.play(
                        listOf(
                            PlayItem(
                                e.episodeTitle ?: e.title, e.url, isLive = false, resumeKey = e.resumeKey,
                                subtitle = "S${e.season} B${e.episode}",
                                meta = WatchMeta("series", e.id, e.title, e.image, e.episodeId, e.season, e.episode, e.episodeTitle, e.wideImage),
                            )
                        ),
                        0,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                Toast.makeText(context, "Bölüm açılamadı: ${ex.friendly()}", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeader("İzlemeye devam et", trailing = Graph.store.activeProfile.name)
            Spacer(Modifier.width(16.dp))
            TvButton(if (editing) "Bitti" else "Düzenle", selected = editing) { editing = !editing }
            Spacer(Modifier.width(16.dp))
            Text(
                when {
                    busy -> "Açılıyor…"
                    editing -> "Kaldırmak istediğiniz karta OK'a basın"
                    else -> "OK basılı tut: listeden kaldır"
                },
                color = Muted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp),
        ) {
            items(entries, key = { it.key }) { e ->
                ContinueCard(
                    entry = e,
                    editing = editing,
                    onClick = { if (editing) remove(e) else resume(e) },
                    onLongClick = { remove(e) },
                )
            }
        }
    }
}

@Composable
private fun ContinueCard(entry: HistoryEntry, editing: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val wide = entry.wideImage
    FocusCard(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier.width(260.dp),
        color = androidx.compose.ui.graphics.Color.Transparent,
        focusedColor = androidx.compose.ui.graphics.Color.Transparent,
        focusScale = 1.05f,
    ) { focused ->
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(146.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .background(fallbackColor(entry.title))
            ) {
                AsyncImage(
                    model = wide ?: entry.image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = if (wide != null) Alignment.Center else Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize(),
                )
                val label = when {
                    entry.positionMs <= 0 -> "Baştan"
                    entry.durationMs > 0 -> "${((entry.durationMs - entry.positionMs) / 60_000).coerceAtLeast(1)} dk kaldı"
                    else -> formatPosition(entry.positionMs)
                }
                Text(
                    label,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                        .background(androidx.compose.ui.graphics.Color(0x99000000))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                )
                val progress = if (entry.durationMs > 0) {
                    (entry.positionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f)
                } else 0f
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(androidx.compose.ui.graphics.Color(0x33FFFFFF))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(Accent)
                    )
                }
                if (editing) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(androidx.compose.ui.graphics.Color(0xB3000000)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "✕  Kaldır",
                            color = androidx.compose.ui.graphics.Color(0xFFFF6B6B),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
            Text(
                entry.title,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
            )
            val sub = if (entry.kind == "series") {
                "S${entry.season} · B${entry.episode}" + (entry.episodeTitle?.let { " — $it" } ?: "")
            } else {
                "Film"
            }
            Text(
                sub,
                color = if (focused) androidx.compose.ui.graphics.Color.White else Muted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}
