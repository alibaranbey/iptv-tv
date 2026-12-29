package com.kendi.iptvtv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kendi.iptvtv.data.CAT_ALL
import com.kendi.iptvtv.data.CAT_FAV
import com.kendi.iptvtv.data.CAT_RECENT
import com.kendi.iptvtv.data.Category
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------- Tema ----------------
val Accent = Color(0xFF3D8BFF)
val Bg = Color(0xFF0B0F17)
val Panel = Color(0xFF161C28)
val PanelLight = Color(0xFF222B3D)
val Muted = Color(0xFF9AA4B5)
val Gold = Color(0xFFFFC53D)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            background = Bg,
            surface = Bg,
            onBackground = Color.White,
            onSurface = Color.White,
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Bg) {
            content()
        }
    }
}

// ---------------- Yükleme durumu ----------------
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val data: T) : Load<T>
    data class Err(val message: String) : Load<Nothing>
}

suspend fun <T> load(block: suspend () -> T): Load<T> =
    try {
        Load.Ok(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Load.Err(e.friendly())
    }

fun Throwable.friendly(): String = when (this) {
    is java.net.UnknownHostException -> "Sunucuya ulaşılamadı. Adresi ve internet bağlantısını kontrol edin."
    is java.net.SocketTimeoutException -> "Sunucu zamanında yanıt vermedi."
    is java.net.ConnectException -> "Sunucuya bağlanılamadı."
    is javax.net.ssl.SSLException -> "Güvenli bağlantı kurulamadı (SSL)."
    is org.json.JSONException -> "Sunucu yanıtı okunamadı."
    is IllegalArgumentException -> "Adres geçersiz. ${message ?: ""}"
    else -> message ?: javaClass.simpleName
}

// ---------------- Biçimlendirme ----------------
fun formatTime(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
fun formatDate(ms: Long): String = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(ms))
fun formatPosition(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
}

// ---------------- Odak yardımcıları ----------------
/** Ekran açıldığında bu FocusRequester'ın bağlı olduğu öğeye odaklanır. */
@Composable
fun rememberInitialFocus(key: Any? = Unit): FocusRequester {
    val fr = remember { FocusRequester() }
    LaunchedEffect(key) {
        delay(120)
        runCatching { fr.requestFocus() }
    }
    return fr
}

/**
 * TV kumandasıyla gezilebilen temel kart. Odaklanınca büyür, çerçeve ve renk alır.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    color: Color = Panel,
    focusedColor: Color = Accent,
    selected: Boolean = false,
    selectedColor: Color = PanelLight,
    shape: Shape = RoundedCornerShape(10.dp),
    focusScale: Float = 1.04f,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) focusScale else 1f, label = "focusScale")
    // Kumandada OK'u basılı tutmayı kendimiz algılıyoruz (TV'de dokunmatik uzun basma yok)
    val longFired = remember { booleanArrayOf(false) }
    val longPressModifier = if (onLongClick == null) Modifier else Modifier.onPreviewKeyEvent { e ->
        val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
        if (!isOk) return@onPreviewKeyEvent false
        when (e.type) {
            KeyEventType.KeyDown -> {
                val native = e.nativeKeyEvent
                if (native.repeatCount == 0) {
                    longFired[0] = false
                    false                       // ilk basış normal tıklama akışına gitsin
                } else {
                    if (!longFired[0] && native.eventTime - native.downTime >= 550) {
                        longFired[0] = true
                        onLongClick()
                    }
                    true                        // tekrar eden basışları yut
                }
            }
            KeyEventType.KeyUp -> {
                if (longFired[0]) {
                    longFired[0] = false
                    true                        // uzun basmadan sonra tıklama tetiklenmesin
                } else {
                    false
                }
            }
            else -> false
        }
    }
    val bg = when {
        focused -> focusedColor
        selected -> selectedColor
        else -> color
    }
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bg)
            .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused?.invoke()
            }
            .then(longPressModifier)
            .combinedClickable(onClick = onClick),
    ) {
        content(focused)
    }
}

@Composable
fun TvButton(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    FocusCard(
        onClick = onClick,
        modifier = modifier,
        focusedColor = Color.White,
        selected = selected,
        selectedColor = Accent.copy(alpha = 0.55f),
        shape = RoundedCornerShape(8.dp),
        focusScale = 1.06f,
    ) { focused ->
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
            color = if (focused) Color.Black else Color.White,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Accent,
            focusedLabelColor = Accent,
            unfocusedBorderColor = Muted,
            unfocusedLabelColor = Muted,
            cursorColor = Accent,
        ),
    )
}

/**
 * Arama kutusu. Kumandayla üzerinden geçerken klavye açılmasın diye önce bir buton gibi durur,
 * OK'a basınca yazı alanına dönüşür.
 */
@Composable
fun SearchBox(query: String, onQueryChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    var editing by remember { mutableStateOf(false) }
    var refocusCard by remember { mutableStateOf(false) }
    if (editing) {
        val fieldFr = remember { FocusRequester() }
        var hadFocus by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(60)
            runCatching { fieldFr.requestFocus() }
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            placeholder = { Text(hint) },
            modifier = modifier
                .fillMaxWidth()
                .focusRequester(fieldFr)
                .onFocusChanged {
                    if (it.isFocused) hadFocus = true
                    else if (hadFocus) editing = false
                },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    refocusCard = true
                    editing = false
                },
                onDone = {
                    refocusCard = true
                    editing = false
                },
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = Muted,
                cursorColor = Accent,
            ),
        )
    } else {
        val cardFr = remember { FocusRequester() }
        LaunchedEffect(refocusCard) {
            if (refocusCard) {
                delay(60)
                runCatching { cardFr.requestFocus() }
                refocusCard = false
            }
        }
        FocusCard(
            onClick = { editing = true },
            modifier = modifier
                .fillMaxWidth()
                .height(52.dp)
                .focusRequester(cardFr),
            focusScale = 1.02f,
        ) { focused ->
            Text(
                text = if (query.isBlank()) "Ara: $hint" else "Ara: $query",
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(horizontal = 16.dp),
                color = if (focused || query.isNotBlank()) Color.White else Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun LoadingBox(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Accent)
            Spacer(Modifier.height(16.dp))
            Text(message, color = Muted)
        }
    }
}

@Composable
fun ErrorBox(message: String, onRetry: () -> Unit) {
    val fr = rememberInitialFocus()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Bir sorun oluştu", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(message, color = Muted)
            Spacer(Modifier.height(24.dp))
            TvButton("Tekrar dene", modifier = Modifier.focusRequester(fr), onClick = onRetry)
        }
    }
}

/**
 * Sol taraftaki kategori sütunu (Tümü, Favoriler ve sunucu kategorileri) + arama kutusu.
 */
@Composable
fun CategoryColumn(
    title: String,
    categories: List<Category>,
    counts: Map<String, Int>,
    totalCount: Int,
    favCount: Int,
    selected: String,
    onSelect: (String) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    selectedFocus: FocusRequester,
    modifier: Modifier = Modifier,
    recentCount: Int? = null,
    extra: List<Pair<Category, Int>> = emptyList(),
) {
    val hasRecent = recentCount != null
    val all = remember(categories, hasRecent, extra) {
        val head = if (hasRecent) {
            listOf(Category(CAT_RECENT, "Son izlenenler"), Category(CAT_FAV, "Favoriler"), Category(CAT_ALL, "Tümü"))
        } else {
            listOf(Category(CAT_ALL, "Tümü"), Category(CAT_FAV, "Favoriler"))
        }
        extra.map { it.first } + head + categories
    }
    val extraCounts = remember(extra) { extra.associate { it.first.id to it.second } }
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        SearchBox(query, onQueryChange, "isim yazın")
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp),
        ) {
            itemsIndexed(all) { _, cat ->
                val count = extraCounts[cat.id] ?: when (cat.id) {
                    CAT_ALL -> totalCount
                    CAT_FAV -> favCount
                    CAT_RECENT -> recentCount ?: 0
                    else -> counts[cat.id] ?: 0
                }
                val isSelected = cat.id == selected
                FocusCard(
                    onClick = { onSelect(cat.id) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .then(if (isSelected) Modifier.focusRequester(selectedFocus) else Modifier)
                        .then(if (isSelected) Modifier.border(2.dp, Accent.copy(alpha = 0.7f), RoundedCornerShape(10.dp)) else Modifier),
                    color = Color.Transparent,
                    focusedColor = FocusBlue,
                    selected = isSelected,
                    selectedColor = Color(0xFF1E2A44),
                    focusScale = 1.02f,
                ) { _ ->
                    Row(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = cat.name,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 14.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        )
                        Text(count.toString(), color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun FavStar(modifier: Modifier = Modifier) {
    Text("★", color = Gold, modifier = modifier.size(20.dp))
}
