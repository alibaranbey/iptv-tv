package com.kendi.iptvtv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.update.UpdateState
import com.kendi.iptvtv.update.Updater

/**
 * Güncelleme durumu kutusu.
 * @param showAll true ise (Ayarlar) "güncel", "denetleniyor" ve hata durumlarını da gösterir;
 * false ise (Ana sayfa) yalnızca yeni sürüm varken görünür.
 */
@Composable
fun UpdatePanel(showAll: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by Updater.state.collectAsState()
    val http = Graph.repo.http

    val visible = showAll || state is UpdateState.Available ||
        state is UpdateState.Downloading || state is UpdateState.ReadyToInstall
    if (!visible) return

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Panel)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        when (val s = state) {
            is UpdateState.Idle -> {
                Text("Güncellemeleri denetlemek için düğmeye basın.", color = Muted)
            }
            is UpdateState.Checking -> {
                Text("Güncellemeler denetleniyor…", color = Muted)
            }
            is UpdateState.UpToDate -> {
                Text("Uygulama güncel.", color = Muted)
            }
            is UpdateState.Error -> {
                Text("Güncelleme denetlenemedi: ${s.message}", color = Color(0xFFFF6B6B))
            }
            is UpdateState.Available -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Yeni sürüm hazır: ${s.info.versionName}", fontWeight = FontWeight.Bold, color = Gold)
                        if (s.info.notes.isNotBlank()) {
                            Text(s.info.notes, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    TvButton("Güncelle") { Updater.download(context, http, s.info) }
                }
            }
            is UpdateState.Downloading -> {
                Text("Güncelleme indiriliyor… %${(s.progress * 100).toInt()}", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { s.progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = Accent,
                    trackColor = PanelLight,
                )
            }
            is UpdateState.ReadyToInstall -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Sürüm ${s.info.versionName} indirildi. Kurmak için \"Yükle\"ye basın.",
                        modifier = Modifier.weight(1f),
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(16.dp))
                    TvButton("Yükle") { Updater.install(context, s.file) }
                }
            }
        }
        if (showAll) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TvButton("Güncellemeleri denetle") { Updater.check(context, http) }
                Text(
                    "Yüklü sürüm: ${Updater.currentVersionName(context)}",
                    color = Muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
