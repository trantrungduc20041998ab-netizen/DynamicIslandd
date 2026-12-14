package com.example.dynamicisland

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import kotlin.math.sin

/** Sóng nhạc 4 cột nhảy theo nhịp. */
class EqualizerView(ctx: Context, private val wPx: Int, private val hPx: Int) : View(ctx) {

    var active: Boolean = true
        set(value) {
            field = value
            if (isAttachedToWindow) updateAnim()
        }

    var color: Int = Color.parseColor("#FF375F")
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val phases = floatArrayOf(0f, 0.31f, 0.62f, 0.17f)
    private var t = 0f
    private var anim: ValueAnimator? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(wPx, hPx)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnim()
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    private fun updateAnim() {
        if (active) {
            if (anim == null) {
                anim = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 900
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        t = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        } else {
            anim?.cancel()
            anim = null
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        paint.color = color
        val n = 4
        val gap = width * 0.16f
        val barW = (width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val f = if (active) (0.3 + 0.7 * abs(sin(2 * Math.PI * (t + phases[i])))).toFloat() else 0.25f
            val h = height * f
            val left = i * (barW + gap)
            val top = (height - h) / 2f
            canvas.drawRoundRect(left, top, left + barW, top + h, barW / 2, barW / 2, paint)
        }
    }
}

/** Thanh tiến trình mảnh bo tròn. */
class ThinProgressView(ctx: Context) : View(ctx) {

    var fraction: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    var color: Int = Color.WHITE
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        paint.color = Color.argb(70, 255, 255, 255)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
        paint.color = color
        canvas.drawRoundRect(0f, 0f, width * fraction, height.toFloat(), r, r, paint)
    }
}
