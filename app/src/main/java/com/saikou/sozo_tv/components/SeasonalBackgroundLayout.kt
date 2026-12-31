package com.saikou.sozo_tv.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.util.AttributeSet
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.saikou.sozo_tv.R
import com.saikou.sozo_tv.components.seasonal.FestiveParticlesRenderer
import com.saikou.sozo_tv.components.seasonal.SnowRenderer
import com.saikou.sozo_tv.data.model.SeasonalTheme

class SeasonalBackgroundLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    private var snow: SnowRenderer? = null
    private var festive: FestiveParticlesRenderer? = null

    private var animator: ValueAnimator? = null
    private var lastFrame = 0L

    private val bgColor: Int by lazy {
        ContextCompat.getColor(context, R.color.netflix_background_primary)
    }

    init {
        clipChildren = false
        clipToPadding = false
    }

    fun setTheme(theme: SeasonalTheme) {
        if (theme == SeasonalTheme.WINTER) {
            if (snow == null) snow = SnowRenderer(context)
            snow?.onSizeChanged(width, height)
        } else {
            snow = null
            festive = null
        }
        if (hasEffects()) startAnim() else stopAnim()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        snow?.onSizeChanged(w, h)
        festive?.onSizeChanged(w, h)
    }

    override fun dispatchDraw(canvas: Canvas) {
        canvas.drawColor(bgColor)
        festive?.draw(canvas)
        snow?.draw(canvas)

        super.dispatchDraw(canvas)
    }

    private fun startAnim() {
        if (animator != null || !isAttachedToWindow || !hasEffects()) return

        lastFrame = SystemClock.uptimeMillis()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val now = SystemClock.uptimeMillis()
                // Snow falls as well at thirty frames, and leaves the box time for the rest.
                if (now - lastFrame < 30) return@addUpdateListener
                val dt = (now - lastFrame).coerceIn(0, 40)
                lastFrame = now

                snow?.update(dt)
                festive?.update(dt)
                if (hasEffects()) postInvalidateOnAnimation()
            }
            start()
        }
    }

    private fun hasEffects() = snow != null || festive != null

    private fun stopAnim() {
        animator?.cancel()
        animator = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (hasEffects()) startAnim()
    }

    override fun onDetachedFromWindow() {
        stopAnim()
        super.onDetachedFromWindow()
    }
}
