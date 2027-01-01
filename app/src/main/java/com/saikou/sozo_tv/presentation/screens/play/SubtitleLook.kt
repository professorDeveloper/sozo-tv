package com.saikou.sozo_tv.presentation.screens.play

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.accessibility.CaptioningManager
import androidx.annotation.OptIn
import androidx.core.content.res.ResourcesCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.local.pref.PreferenceManager
import com.saikou.sozo_tv.data.local.pref.PreferenceManager.SubtitleStyle
import com.saikou.sozo_tv.domain.player.SubtitleSize

/** One description of the subtitles' look, for the player and for the previews of it. */
@OptIn(UnstableApi::class)
object SubtitleLook {

    /** [frameHeight]: the picture to size the text for, when [view] does not lie over it itself. */
    fun apply(view: SubtitleView, style: SubtitleStyle, frameHeight: Int? = null) {
        view.setStyle(
            CaptionStyleCompat(
                style.color,
                if (style.background) Color.argb(180, 0, 0, 0) else Color.TRANSPARENT,
                Color.TRANSPARENT,
                if (style.outline) CaptionStyleCompat.EDGE_TYPE_OUTLINE
                else CaptionStyleCompat.EDGE_TYPE_NONE,
                Color.BLACK,
                typeface(view.context, style),
            )
        )
        if (style.oldSizeSp == null && frameHeight == null) {
            view.setFractionalTextSize(fraction(view.context, style.scale))
        } else {
            view.setFixedTextSize(
                TypedValue.COMPLEX_UNIT_PX, textPx(view.context, style, frameHeight ?: 0)
            )
        }
    }

    fun textPx(context: Context, style: SubtitleStyle, frameHeight: Int): Float =
        style.oldSizeSp?.let { spToPx(context, it) } ?: (fraction(context, style.scale) * frameHeight)

    /** What the size control shows; an old size in sp is measured against a picture that fills the screen. */
    fun percent(context: Context, style: SubtitleStyle): Int {
        val old = style.oldSizeSp ?: return style.scale
        val full = fraction(context, SubtitleSize.DEFAULT) * context.resources.displayMetrics.heightPixels
        return SubtitleSize.percentOf(spToPx(context, old), full)
    }

    fun typeface(context: Context, style: SubtitleStyle): Typeface? = when (style.font) {
        PreferenceManager.Font.DEFAULT -> null
        PreferenceManager.Font.POPPINS -> ResourcesCompat.getFont(context, R.font.poppins)
        PreferenceManager.Font.DAYS -> ResourcesCompat.getFont(context, R.font.days)
        PreferenceManager.Font.MONO -> Typeface.MONOSPACE
    }

    private fun fraction(context: Context, scale: Int): Float {
        val system = context.getSystemService(CaptioningManager::class.java)
            ?.takeIf { it.isEnabled }?.fontScale ?: 1f
        return SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * system * scale / SubtitleSize.DEFAULT
    }

    private fun spToPx(context: Context, sp: Int): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, sp.toFloat(), context.resources.displayMetrics
    )
}
