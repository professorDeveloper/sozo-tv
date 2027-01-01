package com.saikou.sozo_tv.components

import android.content.Context
import android.graphics.Rect
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.data.local.pref.PreferenceManager.SubtitleStyle
import com.saikou.sozo_tv.presentation.screens.play.SubtitleLook

/** A line of subtitles drawn by the player's own view, so that it looks here as it does over a film. */
@OptIn(UnstableApi::class)
class SubtitlePreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    private val text = context.getString(R.string.this_is_how_subtitles_will_look_on_tv)
    private val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG)
    private val subtitles = SubtitleView(context).apply {
        setBottomPaddingFraction(0f)
        setCues(listOf(Cue.Builder().setText(text).build()))
    }

    init {
        contentDescription = text
        addView(subtitles, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun show(style: SubtitleStyle, frameHeight: Int) {
        SubtitleLook.apply(subtitles, style, frameHeight)
        paint.textSize = SubtitleLook.textPx(context, style, frameHeight)
        paint.typeface = SubtitleLook.typeface(context, style)
        requestLayout()
    }

    /** A larger text pushes what is below it down, and [control] is what the viewer is holding. */
    fun keepInReach(control: View) {
        control.post { control.requestRectangleOnScreen(Rect(0, 0, control.width, control.height)) }
    }

    /** The subtitle view fills whatever it is given, so the height of the text is measured for it. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val sides = 2 * (paint.textSize * SIDE_PADDING + 0.5f).toInt()
        val width = (MeasureSpec.getSize(widthMeasureSpec) - sides).coerceAtLeast(1)
        val height = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build().height
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    private companion object {
        /** What media3 leaves free on each side of a cue, as a share of the text size. */
        const val SIDE_PADDING = 0.125f
    }
}
