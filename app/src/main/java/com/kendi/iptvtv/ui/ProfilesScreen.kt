package com.kendi.iptvtv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.DEFAULT_PROFILE
import com.kendi.iptvtv.data.Profile

private const val MAX_PROFILES = 5

private val profileColors = listOf(
    Color(0xFF3D8BFF),
    Color(0xFFE5484D),
    Color(0xFF30A46C),
    Color(0xFFF5A524),
    Color(0xFF8E4EC6),
    Color(0xFF12A594),
)

private sealed interface ProfileDialog {
    data object Add : ProfileDialog
    data class Edit(val profile: Profile) : ProfileDialog
}

/** "Kim izliyor?" ekranı: profil seçme, ekleme, düzenleme ve silme. */
@Composable
fun ProfilesScreen(nav: Nav) {
    val store = Graph.store
    var profiles by remember { mutableStateOf(store.profiles()) }
    var editing by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<ProfileDialog?>(null) }
    val firstFocus = rememberInitialFocus()

    Column(
        Modifier
            .fillMaxSize()
            .padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            if (editing) "Profilleri yönet" else "Kim izliyor?",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (editing) "Düzenlemek istediğiniz profile OK'a basın" else "Her profilin izleme listesi ve favorileri ayrı tutulur",
            color = Muted,
        )
        Spacer(Modifier.height(40.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Top) {
            profiles.forEachIndexed { i, p ->
                ProfileCard(
                    name = p.name,
                    color = profileColors[p.color.mod(profileColors.size)],
                    letter = p.name.trim().take(1).uppercase().ifBlank { "?" },
                    active = p.id == store.activeProfileId,
                    editing = editing,
                    modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                ) {
                    if (editing) {
                        dialog = ProfileDialog.Edit(p)
                    } else {
                        store.switchProfile(p.id)
                        nav.replaceAll(Screen.Home)
                    }
                }
            }
            if (profiles.size < MAX_PROFILES) {
                ProfileCard(
                    name = "Profil ekle",
                    color = PanelLight,
                    letter = "+",
                    active = false,
                    editing = false,
                ) { dialog = ProfileDialog.Add }
            }
        }
        Spacer(Modifier.height(40.dp))
        TvButton(if (editing) "Bitti" else "Profilleri yönet", selected = editing) { editing = !editing }
    }

    when (val d = dialog) {
        null -> Unit
        is ProfileDialog.Add -> ProfileNameDialog(
            title = "Yeni profil",
            initial = "",
            canDelete = false,
            onDismiss = { dialog = null },
            onSave = { name ->
                store.addProfile(name)
                profiles = store.profiles()
                dialog = null
            },
            onDelete = {},
        )
        is ProfileDialog.Edit -> ProfileNameDialog(
            title = "Profili düzenle",
            initial = d.profile.name,
            canDelete = d.profile.id != DEFAULT_PROFILE,
            onDismiss = { dialog = null },
            onSave = { name ->
                store.renameProfile(d.profile.id, name)
                profiles = store.profiles()
                dialog = null
            },
            onDelete = {
                store.deleteProfile(d.profile.id)
                profiles = store.profiles()
                dialog = null
            },
        )
    }
}

@Composable
private fun ProfileCard(
    name: String,
    color: Color,
    letter: String,
    active: Boolean,
    editing: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    FocusCard(
        onClick = onClick,
        modifier = modifier.width(140.dp),
        color = Color.Transparent,
        focusedColor = Color.White.copy(alpha = 0.12f),
        shape = RoundedCornerShape(16.dp),
        focusScale = 1.08f,
    ) { _ ->
        Column(
            Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(110.dp)
                    .clip(CircleShape)
                    .background(color),
                contentAlignment = Alignment.Center,
            ) {
                Text(letter, fontSize = 48.sp, fontWeight = FontWeight.Bold, color = Color.White)
                if (editing) {
                    Box(
                        Modifier
                            .size(110.dp)
                            .background(Color(0x88000000)),
                        contentAlignment = Alignment.Center,
                    ) { Text("✎", fontSize = 40.sp, color = Color.White) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            )
            if (active && !editing) {
                Text("şu an", color = Muted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun ProfileNameDialog(
    title: String,
    initial: String,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    var confirmDelete by remember { mutableStateOf(false) }
    val focus = rememberInitialFocus()

    fun save() {
        val n = name.trim()
        if (n.isNotEmpty()) onSave(n)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(if (confirmDelete) "Profil silinsin mi?" else title) },
        text = {
            if (confirmDelete) {
                Text("\"$initial\" profili ve bu profilin izleme listesi, favorileri ve kaldığı yerler silinecek. Bu geri alınamaz.")
            } else {
                Column {
                    TvTextField(
                        name,
                        { name = it.take(20) },
                        "Profil adı",
                        modifier = Modifier.focusRequester(focus),
                        imeAction = ImeAction.Done,
                        onDone = { save() },
                    )
                }
            }
        },
        confirmButton = {
            if (confirmDelete) {
                TvButton("Evet, sil") { onDelete() }
            } else {
                TvButton("Kaydet") { save() }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (canDelete && !confirmDelete) {
                    TvButton("Sil") { confirmDelete = true }
                }
                TvButton("Vazgeç") { if (confirmDelete) confirmDelete = false else onDismiss() }
            }
        },
    )
}
