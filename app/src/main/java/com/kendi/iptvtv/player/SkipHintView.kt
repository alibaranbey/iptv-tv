package com.kendi.iptvtv.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * Oynatıcının sağ altındaki "İntroyu geç" hapı ve "Sonraki bölüm" kartı.
 * Odaklanabilir değil: OK/Geri tuşlarını PlayerActivity yakalar.
 */
class SkipHintView(context: Context) : FrameLayout(context) {

    private fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private fun rounded(fill: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 0f) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0f) setStroke(dp(strokeDp), strokeColor)
        }

    private fun text(sizeSp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = if (bold) Typeface.create(medium, Typeface.BOLD) else medium
        includeFontPadding = false
    }

    /** Küçük "OK" tuş rozeti */
    private fun okBadge(): TextView = text(11f, Color.WHITE, bold = true).apply {
        text = "OK"
        letterSpacing = 0.08f
        background = rounded(0x33FFFFFF, 5f, 0x66FFFFFF, 1f)
        setPadding(dp(7f), dp(3f), dp(7f), dp(3f))
    }

    // ---------------- İntroyu geç hapı ----------------
    private val introPill = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(0xD9121212.toInt(), 26f, 0x59FFFFFF, 1.5f)
        setPadding(dp(20f), dp(11f), dp(14f), dp(11f))
        addView(text(17f, Color.WHITE, bold = true).apply { text = "»" })
        addView(text(15f, Color.WHITE).apply {
            text = "İntroyu geç"
            setPadding(dp(10f), 0, dp(14f), 0)
        })
        addView(okBadge())
        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END)
        visibility = View.GONE
    }

    // ---------------- Sonraki bölüm kartı ----------------
    private val nextTitle = text(15f, Color.WHITE, bold = true).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val nextSubtitle = text(12f, 0xFFB4BCC8.toInt()).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, dp(3f), 0, 0)
    }
    private val countdownText = text(20f, Color.WHITE, bold = true).apply {
        gravity = Gravity.CENTER
        minWidth = dp(28f)
    }
    private val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
        isIndeterminate = false
        progressTintList = ColorStateList.valueOf(Color.WHITE)
        progressBackgroundTintList = ColorStateList.valueOf(0x26FFFFFF)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(3f))
    }

    private val nextCard = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(0xEB141414.toInt(), 14f, 0x40FFFFFF, 1f)
        clipToOutline = true

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        }
        // Oynat simgesi: beyaz daire içinde siyah üçgen
        row.addView(text(15f, Color.BLACK, bold = true).apply {
            text = "▶"
            gravity = Gravity.CENTER
            setPadding(dp(3f), 0, 0, 0)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
            }
            layoutParams = LinearLayout.LayoutParams(dp(38f), dp(38f))
        })
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), 0, dp(10f), 0)
            addView(text(10f, 0xFF8FA3BF.toInt(), bold = true).apply {
                text = "SONRAKİ BÖLÜM"
                letterSpacing = 0.12f
                setPadding(0, 0, 0, dp(3f))
            })
            addView(nextTitle)
            addView(nextSubtitle)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(texts)
        row.addView(countdownText)
        row.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(10f), 1) })
        row.addView(okBadge())
        addView(row)
        addView(progress)
        layoutParams = FrameLayout.LayoutParams(dp(330f), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END)
        visibility = View.GONE
    }

    init {
        addView(introPill)
        addView(nextCard)
    }

    private fun fadeIn(v: View) {
        if (v.visibility == View.VISIBLE && v.alpha == 1f) return
        v.animate().cancel()
        v.alpha = 0f
        v.translationY = dp(14f).toFloat()
        v.visibility = View.VISIBLE
        v.animate().alpha(1f).translationY(0f).setDuration(220).start()
    }

    private fun fadeOut(v: View) {
        if (v.visibility != View.VISIBLE) return
        v.animate().cancel()
        v.animate().alpha(0f).translationY(dp(10f).toFloat()).setDuration(160)
            .withEndAction { v.visibility = View.GONE }
            .start()
    }

    fun showIntro() {
        fadeOut(nextCard)
        fadeIn(introPill)
    }

    /**
     * @param secondsLeft geri sayım (null: geri sayım yok, sadece düğme)
     * @param fraction 0..1 arası geri sayım ilerlemesi
     */
    fun showNext(title: String, subtitle: String?, secondsLeft: Int?, fraction: Float) {
        nextTitle.text = title
        nextSubtitle.text = subtitle.orEmpty()
        nextSubtitle.visibility = if (subtitle.isNullOrBlank()) View.GONE else View.VISIBLE
        if (secondsLeft != null) {
            countdownText.text = secondsLeft.toString()
            countdownText.visibility = View.VISIBLE
            progress.visibility = View.VISIBLE
            progress.progress = (fraction.coerceIn(0f, 1f) * 1000).toInt()
        } else {
            countdownText.visibility = View.GONE
            progress.visibility = View.GONE
        }
        fadeOut(introPill)
        fadeIn(nextCard)
    }

    fun hideAll() {
        fadeOut(introPill)
        fadeOut(nextCard)
    }
}
