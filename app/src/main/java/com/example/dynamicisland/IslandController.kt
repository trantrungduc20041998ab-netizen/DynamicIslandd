package com.example.dynamicisland

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.TimeInterpolator
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Điều khiển đảo:
 *  - persistent: hoạt động chạy nền (nhạc, cuộc gọi, hẹn giờ, tiến trình) -> dạng thu gọn + bong bóng phụ
 *  - flash: sự kiện tức thời (thông báo, sạc, Bluetooth...) -> bung ra rồi thu lại
 */
class IslandController(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = ctx.getSharedPreferences("island", Context.MODE_PRIVATE)
    private val density = ctx.resources.displayMetrics.density

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val DIM = Color.argb(180, 255, 255, 255)

    private val persistent = LinkedHashMap<String, IslandItem>()
    private var expandedItem: IslandItem? = null

    private var shell: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var shownKey: String? = null
    private var shownExpanded = false
    private var animator: ValueAnimator? = null

    private var bubble: ImageView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var tickView: ThinProgressView? = null
    private var tickItem: IslandItem? = null

    private fun dp(v: Int) = (v * density).toInt()
    private val camW get() = dp(prefs.getInt("cw", 44))
    private val islandH get() = dp(prefs.getInt("ch", 34))
    private val topY get() = dp(prefs.getInt("top", 10))
    private val zoneW get() = dp(52)
    private val compactW get() = camW + 2 * zoneW
    private val expandedW get() =
        minOf(dp(370), ctx.resources.displayMetrics.widthPixels - dp(20))

    private val overlayType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
    private val overlayFlags =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

    private val collapseRunnable = Runnable {
        expandedItem = null
        render()
    }

    private val tick = object : Runnable {
        override fun run() {
            val v = tickView ?: return
            val p = tickItem?.progressProvider?.invoke()
            if (p != null && p >= 0f) v.fraction = p
            handler.postDelayed(this, 500)
        }
    }

    // ---------------------------------------------------------------- API

    /** Sự kiện tức thời. */
    fun flash(item: IslandItem) {
        handler.post {
            val cur = expandedItem
            if (cur != null && cur.sticky) return@post
            expandedItem = item
            schedule(item, item.durationMs)
            render()
        }
    }

    /** Hoạt động chạy nền; announce = bung ra ngắn để báo có thay đổi. */
    fun upsert(item: IslandItem, announce: Boolean) {
        handler.post {
            val isNew = !persistent.containsKey(item.key)
            persistent[item.key] = item
            val cur = expandedItem
            val showNow = item.sticky || ((isNew || announce) && cur?.sticky != true)
            if (showNow) {
                expandedItem = item
                schedule(item, item.durationMs)
            } else if (cur?.key == item.key) {
                expandedItem = item
                if (cur.sticky && !item.sticky) schedule(item, item.durationMs)
            }
            render()
        }
    }

    fun remove(key: String) {
        handler.post {
            persistent.remove(key)
            if (expandedItem?.key == key) {
                expandedItem = null
                handler.removeCallbacks(collapseRunnable)
            }
            render()
        }
    }

    fun hide() {
        handler.post {
            handler.removeCallbacks(collapseRunnable)
            handler.removeCallbacks(tick)
            persistent.clear()
            expandedItem = null
            animator?.cancel()
            removeBubble()
            removeShell()
        }
    }

    // ------------------------------------------------------------ render

    private fun schedule(item: IslandItem, ms: Long) {
        handler.removeCallbacks(collapseRunnable)
        if (!item.sticky) handler.postDelayed(collapseRunnable, ms)
    }

    private fun render() {
        val ordered = persistent.values.sortedByDescending { it.kind.priority }
        val exp = expandedItem
        val shown = exp ?: ordered.firstOrNull()
        if (shown == null) {
            hideAnimated()
            removeBubble()
            return
        }
        showItem(shown, exp != null)
        updateBubble(ordered.firstOrNull { it.key != shown.key })
    }

    private fun showItem(item: IslandItem, expanded: Boolean) {
        val first = shell == null
        if (first && !addShell()) return
        val s = shell ?: return
        val p = params ?: return
        val same = !first && shownKey == item.key && shownExpanded == expanded
        val wasExpanded = !first && shownExpanded

        handler.removeCallbacks(tick)
        tickView = null
        tickItem = null

        val content = if (expanded) buildExpanded(item) else buildCompact(item)
        val targetW = if (expanded) expandedW else compactW
        content.measure(
            View.MeasureSpec.makeMeasureSpec(targetW, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val targetH = if (expanded) maxOf(content.measuredHeight, islandH) else islandH

        s.removeAllViews()
        s.addView(content, FrameLayout.LayoutParams(MATCH, MATCH))
        content.alpha = if (same) 1f else 0f

        shownKey = item.key
        shownExpanded = expanded
        p.y = topY
        if (expanded && !wasExpanded) s.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

        val interp: TimeInterpolator =
            if (expanded) OvershootInterpolator(0.9f) else DecelerateInterpolator()
        animateTo(targetW, targetH, interp, if (expanded) 380L else 280L) {
            if (!same) content.animate().alpha(1f).setDuration(180).start()
        }
    }

    private fun addShell(): Boolean {
        val s = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(40).toFloat()
            }
            clipToOutline = true
        }
        val p = WindowManager.LayoutParams(
            camW, islandH, overlayType, overlayFlags, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = topY
        }
        return try {
            wm.addView(s, p)
            shell = s
            params = p
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun hideAnimated() {
        val s = shell ?: return
        handler.removeCallbacks(tick)
        tickView = null
        tickItem = null
        shownKey = null
        s.getChildAt(0)?.animate()?.alpha(0f)?.setDuration(100)?.start()
        animateTo(camW, islandH, DecelerateInterpolator(), 240L) { removeShell() }
    }

    private fun removeShell() {
        shell?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        shell = null
        params = null
        shownKey = null
        shownExpanded = false
    }

    private fun animateTo(w: Int, h: Int, interp: TimeInterpolator, dur: Long, end: (() -> Unit)? = null) {
        val p = params ?: return
        val v = shell ?: return
        animator?.cancel()
        val w0 = p.width
        val h0 = p.height
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = dur
            interpolator = interp
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                p.width = (w0 + (w - w0) * f).toInt()
                p.height = (h0 + (h - h0) * f).toInt()
                if (v.isAttachedToWindow) {
                    try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
                }
                positionBubble()
            }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(a: Animator) { cancelled = true }
                override fun onAnimationEnd(a: Animator) { if (!cancelled) end?.invoke() }
            })
            start()
        }
    }

    // ------------------------------------------------------------ bubble

    private fun updateBubble(item: IslandItem?) {
        if (item == null || shell == null) {
            removeBubble()
            return
        }
        if (bubble == null) {
            val iv = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setPadding(dp(6), dp(6), dp(6), dp(6))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.BLACK)
                }
                outlineProvider = ViewOutlineProvider.BACKGROUND
                clipToOutline = true
            }
            val bp = WindowManager.LayoutParams(
                islandH, islandH, overlayType, overlayFlags, PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = topY
            }
            try {
                wm.addView(iv, bp)
            } catch (e: Exception) {
                return
            }
            bubble = iv
            bubbleParams = bp
        }
        val iv = bubble ?: return
        iv.setImageDrawable(item.iconCopy())
        iv.setOnClickListener {
            expandedItem = item
            schedule(item, 6000)
            render()
        }
        positionBubble()
    }

    private fun positionBubble() {
        val p = params ?: return
        val bp = bubbleParams ?: return
        val b = bubble ?: return
        bp.x = p.width / 2 + bp.width / 2 + dp(6)
        bp.y = p.y
        try { wm.updateViewLayout(b, bp) } catch (_: Exception) {}
    }

    private fun removeBubble() {
        bubble?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        bubble = null
        bubbleParams = null
    }

    // ------------------------------------------------------------- views

    private fun iconView(item: IslandItem, size: Int): ImageView {
        val iv = ImageView(ctx)
        iv.setImageDrawable(item.iconCopy())
        val tint = item.tint
        if (tint != null) {
            iv.scaleType = ImageView.ScaleType.CENTER_INSIDE
            val pad = size / 5
            iv.setPadding(pad, pad, pad, pad)
            iv.setColorFilter(tint)
            iv.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(item.accent)
            }
        } else {
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            val r = size / 4.5f
            iv.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, r)
                }
            }
            iv.clipToOutline = true
        }
        return iv
    }

    private fun trailingView(item: IslandItem, compact: Boolean): View? {
        return when {
            item.kind == Kind.MEDIA ->
                EqualizerView(ctx, if (compact) dp(22) else dp(30), if (compact) dp(16) else dp(24)).apply {
                    color = item.accent
                    active = item.playing
                }
            item.chronoBase != 0L ->
                Chronometer(ctx).apply {
                    base = item.chronoBase
                    isCountDown = item.chronoDown
                    setTextColor(item.accent)
                    textSize = if (compact) 12f else 20f
                    typeface = Typeface.DEFAULT_BOLD
                    start()
                }
            item.progress >= 0f && compact ->
                TextView(ctx).apply {
                    text = "${(item.progress * 100).toInt()}%"
                    setTextColor(item.accent)
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                }
            compact && item.kind != Kind.CALL && !item.text.isNullOrBlank() ->
                TextView(ctx).apply {
                    text = item.text
                    setTextColor(item.accent)
                    textSize = 11f
                    maxLines = 1
                    typeface = Typeface.DEFAULT_BOLD
                }
            else -> null
        }
    }

    private fun buildCompact(item: IslandItem): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val lead = FrameLayout(ctx)
        lead.addView(iconView(item, dp(24)), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        row.addView(lead, LinearLayout.LayoutParams(zoneW, MATCH))
        row.addView(View(ctx), LinearLayout.LayoutParams(camW, 1))
        val trail = FrameLayout(ctx)
        trailingView(item, true)?.let {
            trail.addView(it, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        }
        row.addView(trail, LinearLayout.LayoutParams(zoneW, MATCH))
        row.setOnClickListener {
            expandedItem = item
            schedule(item, 6000)
            render()
        }
        return row
    }

    private fun buildExpanded(item: IslandItem): View {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val isz = if (item.kind == Kind.MEDIA) dp(56) else dp(44)
        head.addView(iconView(item, isz), LinearLayout.LayoutParams(isz, isz).apply { marginEnd = dp(12) })

        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(ctx).apply {
            text = item.title ?: ""
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (!item.text.isNullOrBlank()) {
            texts.addView(TextView(ctx).apply {
                text = item.text
                setTextColor(DIM)
                textSize = 13f
                maxLines = if (item.kind == Kind.NOTIF) 2 else 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        head.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f))
        trailingView(item, false)?.let {
            head.addView(it, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(10) })
        }
        col.addView(head)

        val initial = item.progressProvider?.invoke() ?: item.progress
        if (initial >= 0f) {
            val bar = ThinProgressView(ctx).apply {
                color = if (item.kind == Kind.MEDIA) Color.WHITE else item.accent
                fraction = initial
            }
            col.addView(bar, LinearLayout.LayoutParams(MATCH, dp(4)).apply { topMargin = dp(14) })
            if (item.progressProvider != null) {
                tickView = bar
                tickItem = item
                handler.postDelayed(tick, 500)
            }
        }

        if (item.kind == Kind.MEDIA) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            fun btn(res: Int, big: Boolean, cb: (() -> Unit)?) {
                val sz = if (big) dp(56) else dp(48)
                val iv = ImageView(ctx).apply {
                    setImageResource(res)
                    setColorFilter(Color.WHITE)
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setOnClickListener { cb?.invoke() }
                }
                row.addView(iv, LinearLayout.LayoutParams(sz, sz).apply {
                    marginStart = dp(14)
                    marginEnd = dp(14)
                })
            }
            btn(android.R.drawable.ic_media_previous, false, item.onPrev)
            btn(
                if (item.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                true, item.onToggle
            )
            btn(android.R.drawable.ic_media_next, false, item.onNext)
            col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
        } else if (item.actions.isNotEmpty()) {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            item.actions.forEachIndexed { i, a ->
                val tv = TextView(ctx).apply {
                    text = a.label
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    maxLines = 1
                    setPadding(dp(8), dp(11), dp(8), dp(11))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(24).toFloat()
                        setColor(a.color)
                    }
                    setOnClickListener { a.run() }
                }
                row.addView(tv, LinearLayout.LayoutParams(0, WRAP, 1f).apply {
                    if (i > 0) marginStart = dp(10)
                })
            }
            col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) })
        }

        col.setOnClickListener {
            item.onClick?.invoke()
            if (!item.sticky) {
                handler.removeCallbacks(collapseRunnable)
                expandedItem = null
                render()
            }
        }
        return col
    }
}
