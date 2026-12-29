package com.kendi.iptvtv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.data.DEFAULT_PROFILE
import com.kendi.iptvtv.data.Profile
import kotlinx.coroutines.delay

private const val MAX_PROFILES = 5

private sealed interface ProfileEdit {
    data object Add : ProfileEdit
    data class Edit(val profile: Profile) : ProfileEdit
}

@Composable
fun ProfilesScreen(nav: Nav) {
    val store = Graph.store
    var profiles by remember { mutableStateOf(store.profiles()) }
    var managing by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<ProfileEdit?>(null) }
    val firstFocus = rememberInitialFocus()
    var refocus by remember { mutableStateOf(false) }

    androidx.activity.compose.BackHandler(enabled = editor != null) {
        editor = null
        refocus = true
    }

    LaunchedEffect(refocus) {
        if (refocus) {
            delay(80)
            runCatching { firstFocus.requestFocus() }
            refocus = false
        }
    }

    Row(
        Modifier
            .fillMaxSize()
            .background(Ground)
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(if (managing) "Profilleri düzenle" else "Kim izliyor?", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(6.dp))
            Text(
                if (managing) "Düzenlemek istediğiniz profile OK'a basın"
                else "Her profilin kendi izleme geçmişi, favorileri ve ayarları var",
                color = Muted,
                fontSize = 14.sp,
            )
            Spacer(Modifier.height(36.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.Top) {
                profiles.forEachIndexed { i, p ->
                    ProfileTile(
                        profile = p,
                        active = p.id == store.activeProfileId,
                        managing = managing,
                        modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    ) {
                        if (managing) {
                            editor = ProfileEdit.Edit(p)
                        } else {
                            store.switchProfile(p.id)
                            nav.replaceAll(Screen.Home)
                        }
                    }
                }
                if (profiles.size < MAX_PROFILES) {
                    AddTile { editor = ProfileEdit.Add }
                }
            }
            Spacer(Modifier.height(36.dp))
            TvButton(if (managing) "Bitti" else "Profilleri düzenle", selected = managing) { managing = !managing }
        }

        val e = editor
        if (e != null) {
            ProfileEditor(
                initial = (e as? ProfileEdit.Edit)?.profile,
                suggestedColor = (0 until ProfileColors.size).firstOrNull { c -> profiles.none { it.color == c } } ?: 0,
                onCancel = {
                    editor = null
                    refocus = true
                },
                onSave = { name, color, icon ->
                    when (e) {
                        ProfileEdit.Add -> store.addProfile(name, color, icon)
                        is ProfileEdit.Edit -> store.updateProfile(e.profile.id, name, color, icon)
                    }
                    profiles = store.profiles()
                    editor = null
                    refocus = true
                },
                onDelete = if (e is ProfileEdit.Edit && e.profile.id != DEFAULT_PROFILE) ({
                    store.deleteProfile(e.profile.id)
                    profiles = store.profiles()
                    editor = null
                    refocus = true
                }) else null,
            )
        }
    }
}

@Composable
private fun ProfileTile(profile: Profile, active: Boolean, managing: Boolean, modifier: Modifier, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = modifier.width(130.dp),
        color = Color.Transparent,
        focusedColor = Color.Transparent,
        focusScale = 1.08f,
    ) { focused ->
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                ProfileAvatar(
                    profile,
                    108.dp,
                    Modifier.border(4.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(30.dp)),
                )
                if (managing) {
                    Box(
                        Modifier
                            .size(108.dp)
                            .clip(RoundedCornerShape(30.dp))
                            .background(Color(0x88000000)),
                        contentAlignment = Alignment.Center,
                    ) { Text("✎", fontSize = 36.sp) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                profile.name,
                fontSize = 15.sp,
                fontWeight = if (focused || active) FontWeight.Bold else FontWeight.Medium,
                color = if (focused) Color.White else Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (active && !managing) Text("şu an", color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun AddTile(onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.width(130.dp),
        color = Color.Transparent,
        focusedColor = Color.Transparent,
        focusScale = 1.08f,
    ) { focused ->
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(108.dp)
                    .clip(RoundedCornerShape(30.dp))
                    .background(if (focused) Color.White.copy(alpha = 0.1f) else Color.Transparent)
                    .border(2.dp, if (focused) Color.White else Color(0xFF5A6478), RoundedCornerShape(30.dp)),
                contentAlignment = Alignment.Center,
            ) { Text("+", fontSize = 40.sp, color = Color(0xFFC7CFDB)) }
            Spacer(Modifier.height(10.dp))
            Text("Profil ekle", fontSize = 15.sp, color = if (focused) Color.White else Muted)
        }
    }
}

/** Sağdan açılan profil düzenleme paneli: ad, renk, simge. */
@Composable
private fun ProfileEditor(
    initial: Profile?,
    suggestedColor: Int,
    onCancel: () -> Unit,
    onSave: (String, Int, String) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var color by remember(initial) { mutableIntStateOf(initial?.color ?: suggestedColor) }
    var icon by remember(initial) { mutableStateOf(initial?.icon ?: "") }
    var confirmDelete by remember(initial) { mutableStateOf(false) }
    var error by remember(initial) { mutableStateOf<String?>(null) }
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(initial) {
        delay(120)
        runCatching { nameFocus.requestFocus() }
    }

    fun save() {
        val n = name.trim()
        if (n.isEmpty()) {
            error = "Bir ad yazın"
            return
        }
        onSave(n.take(20), color, icon)
    }

    Column(
        Modifier
            .width(380.dp)
            .fillMaxHeight()
            .background(Color(0xFF121826))
            .padding(horizontal = 28.dp, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (initial == null) "Yeni profil" else "Profili düzenle", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProfileAvatar(Profile("", name.ifBlank { "?" }, color, icon), 64.dp)
            Spacer(Modifier.width(14.dp))
            Text("Adını yaz, bir renk ve simge seç", color = Muted, fontSize = 12.sp)
        }
        TvTextField(
            name,
            {
                name = it.take(20)
                error = null
            },
            "Profil adı",
            modifier = Modifier.focusRequester(nameFocus),
            imeAction = ImeAction.Done,
            onDone = { save() },
        )
        error?.let { Text(it, color = Color(0xFFFF6B6B), fontSize = 12.sp) }

        Text("Renk", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProfileColors.forEachIndexed { i, c ->
                FocusCard(
                    onClick = { color = i },
                    modifier = Modifier.size(32.dp),
                    color = c,
                    focusedColor = c,
                    shape = CircleShape,
                    focusScale = 1.2f,
                ) { _ ->
                    if (i == color) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .border(3.dp, Color.White, CircleShape)
                        )
                    }
                }
            }
        }

        Text("Simge", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ProfileIcons.chunked(6).forEach { rowIcons ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowIcons.forEach { g ->
                        val sel = g == icon
                        FocusCard(
                            onClick = { icon = g },
                            modifier = Modifier.size(width = 46.dp, height = 40.dp),
                            color = if (sel) profileColor(color) else Color(0xFF1A2232),
                            focusedColor = FocusBlue,
                            shape = RoundedCornerShape(10.dp),
                            focusScale = 1.1f,
                        ) { _ ->
                            Text(
                                g.ifBlank { name.trim().take(1).uppercase().ifBlank { "A" } },
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.align(Alignment.Center),
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.weight(1f))
        if (confirmDelete) {
            Text("\"${initial?.name}\" profili ve izleme geçmişi, favorileri silinecek. Geri alınamaz.", color = Color(0xFFFFB4B4), fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton("Evet, sil") { onDelete?.invoke() }
                TvButton("Vazgeç") { confirmDelete = false }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                TvButton("Kaydet") { save() }
                TvButton("Vazgeç") { onCancel() }
                if (onDelete != null) TvButton("Sil") { confirmDelete = true }
            }
        }
    }
}
