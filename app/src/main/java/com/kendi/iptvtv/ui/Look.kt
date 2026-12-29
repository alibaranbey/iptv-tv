package com.kendi.iptvtv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.kendi.iptvtv.data.Profile

/** Yeni görünümün zemin rengi (biraz daha koyu lacivert). */
val Ground = Color(0xFF090D15)

/** Profil renkleri. İlk altısı eski sürümle aynı sırada: kayıtlı profillerin rengi değişmesin. */
val ProfileColors = listOf(
    Color(0xFF3D8BFF),
    Color(0xFFE5484D),
    Color(0xFF30A46C),
    Color(0xFFF5A524),
    Color(0xFF8E4EC6),
    Color(0xFF12A594),
    Color(0xFFD6409F),
    Color(0xFF6B7280),
)

/** Profil simgeleri; boş olan "adın baş harfi" demek. */
val ProfileIcons = listOf("", "★", "♥", "●", "♪", "▶", "◆", "☾", "✿", "☀", "✚", "▲")

fun profileColor(index: Int): Color = ProfileColors[index.mod(ProfileColors.size)]

@Composable
fun ProfileAvatar(profile: Profile, size: Dp, modifier: Modifier = Modifier) {
    val color = profileColor(profile.color)
    val ink = if (profile.color.mod(ProfileColors.size) == 3) Color(0xFF1A1205) else Color.White
    val glyph = profile.icon.ifBlank { profile.name.trim().take(1).uppercase().ifBlank { "?" } }
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, color = ink, fontWeight = FontWeight.ExtraBold, fontSize = (size.value * 0.4f).sp)
    }
}

/** Bölüm başlığı: solda renkli ince çizgi. */
@Composable
fun SectionHeader(title: String, bar: Color = FocusBlue, trailing: String? = null, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .width(4.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(bar)
        )
        Spacer(Modifier.width(10.dp))
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            Text(trailing, fontSize = 12.sp, color = Muted)
        }
    }
}

/** Sarı puan rozeti (★ 7.9). */
@Composable
fun RatingBadge(rating: String?) {
    val r = rating?.trim()?.takeIf { it.isNotEmpty() && it != "0" && it != "0.0" } ?: return
    val shown = r.toDoubleOrNull()?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: r
    Text(
        "★ $shown",
        color = Color(0xFF111111),
        fontSize = 12.sp,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFFF5C518))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/**
 * Tüm alanı kaplayan arka plan görseli; yazılar okunsun diye soldan ve alttan koyulaşır.
 * [isPoster] ise (gerçek arka plan yok, dikey afiş var) görsel daha soluk kullanılır.
 */
@Composable
fun BoxScope.HeroBackdrop(image: String?, isPoster: Boolean = false, fallback: Color = Color(0xFF1A2333)) {
    Box(
        Modifier
            .matchParentSize()
            .background(fallback)
    )
    if (!image.isNullOrBlank()) {
        AsyncImage(
            model = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = if (isPoster) Alignment.Center else Alignment.TopCenter,
            modifier = Modifier
                .matchParentSize()
                .alpha(if (isPoster) 0.35f else 0.85f),
        )
    }
    Box(
        Modifier
            .matchParentSize()
            .background(
                Brush.horizontalGradient(
                    0f to Ground,
                    0.38f to Ground.copy(alpha = 0.88f),
                    0.8f to Ground.copy(alpha = 0.2f),
                    1f to Ground.copy(alpha = 0.1f),
                )
            )
    )
    Box(
        Modifier
            .matchParentSize()
            .background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Ground))
    )
}

/** Afiş ya da geniş görsel; görsel yoksa adıyla düz renkli kutu. */
@Composable
fun ArtImage(image: String?, title: String, modifier: Modifier = Modifier, fallback: Color = PanelLight) {
    Box(modifier.background(fallback)) {
        if (image.isNullOrBlank()) {
            Text(
                title,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                lineHeight = 16.sp,
                maxLines = 3,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp),
            )
        } else {
            AsyncImage(
                model = image,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Başlıktan sabit, hoş bir yedek renk (görseli olmayan içerikler için). */
fun fallbackColor(seed: String): Color {
    val palette = listOf(0xFF3B2F5C, 0xFF1F4D4A, 0xFF5C2F2F, 0xFF2F4A5C, 0xFF4A3F1F, 0xFF1F3A5F, 0xFF3F2F4A)
    return Color(palette[(seed.hashCode() and 0x7fffffff) % palette.size])
}
