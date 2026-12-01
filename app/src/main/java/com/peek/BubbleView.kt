package com.peek

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.view.View

/**
 * The floating control. Two shapes:
 *  - a tab tucked into the left or right edge: pause/resume, camera, close (top to bottom);
 *  - a round bubble that floats anywhere (hold the tab to get it). Tapping it opens [MenuView].
 */
class BubbleView(ctx: Context) : View(ctx) {

    var paused = false
        set(v) { field = v; invalidate() }
    var pressed = -1
        set(v) { field = v; invalidate() }
    var left = false            // docked on the left edge (rounded side faces right)
        set(v) { field = v; invalidate() }
    var round = false           // floating bubble instead of the edge tab
        set(v) { field = v; invalidate() }

    private val icon: Bitmap? by lazy { BitmapFactory.decodeResource(resources, R.drawable.ic_mono) }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val r = RectF(0f, 0f, width.toFloat(), height.toFloat())
        if (round) drawRound(c, r, paused, pressed >= 0, icon, d)
        else draw(c, r, paused, pressed, d, left)
    }

    companion object {
        const val SECTIONS = 3
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val white = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        const val BLUE = 0xF21A73E8.toInt()
        const val GREY = 0xF25F6368.toInt()
        const val RED = 0xF2D93025.toInt()

        fun section(y: Float, h: Int) = (y / (h / SECTIONS.toFloat())).toInt().coerceIn(0, SECTIONS - 1)

        /** The edge tab. [left] mirrors it for the left edge. */
        fun draw(c: Canvas, r: RectF, paused: Boolean, pressed: Int, d: Float, left: Boolean = false) {
            val rad = r.width() * 0.5f
            val radii = if (left) floatArrayOf(0f, 0f, rad, rad, rad, rad, 0f, 0f)
                else floatArrayOf(rad, rad, 0f, 0f, 0f, 0f, rad, rad)
            val shape = Path().apply { addRoundRect(r, radii, Path.Direction.CW) }
            p.style = Paint.Style.FILL
            p.colorFilter = null
            p.color = if (paused) GREY else BLUE
            c.drawPath(shape, p)

            val sh = r.height() / SECTIONS
            if (pressed >= 0) {
                p.color = 0x40FFFFFF
                c.save(); c.clipPath(shape)
                c.drawRect(r.left, r.top + sh * pressed, r.right, r.top + sh * (pressed + 1), p)
                c.restore()
            }

            // Divider lines, kept off the rounded side.
            p.color = 0x50FFFFFF
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1 * d
            val a = if (left) 0.18f else 0.28f
            val b = if (left) 0.28f else 0.18f
            for (i in 1 until SECTIONS) {
                val y = r.top + sh * i
                c.drawLine(r.left + r.width() * a, y, r.right - r.width() * b, y, p)
            }

            val cx = r.left + r.width() * (if (left) 0.46f else 0.54f)
            val s = r.width() * 0.17f
            glyph(c, 0, cx, r.top + sh * 0.5f, s, paused, d)
            glyph(c, 1, cx, r.top + sh * 1.5f, s, paused, d)
            glyph(c, 2, cx, r.top + sh * 2.5f, s, paused, d)
        }

        /** The floating bubble: a circle with Peek's mark. */
        fun drawRound(c: Canvas, r: RectF, paused: Boolean, pressed: Boolean, icon: Bitmap?, d: Float) {
            val cx = r.centerX(); val cy = r.centerY()
            val rad = minOf(r.width(), r.height()) / 2 - 2 * d
            p.colorFilter = null
            p.style = Paint.Style.FILL
            p.color = 0x33000000
            c.drawCircle(cx, cy + 1.5f * d, rad, p)            // soft shadow
            p.color = if (paused) GREY else BLUE
            c.drawCircle(cx, cy, rad, p)
            if (pressed) { p.color = 0x33FFFFFF; c.drawCircle(cx, cy, rad, p) }
            if (paused) {
                glyph(c, 0, cx, cy, rad * 0.32f, true, d)      // paused: show the play mark
            } else if (icon != null) {
                val k = rad * 1.25f
                p.colorFilter = white
                c.drawBitmap(icon, null, RectF(cx - k / 2, cy - k / 2, cx + k / 2, cy + k / 2), p)
                p.colorFilter = null
            }
        }

        /** Icons shared by the tab and the menu: 0 pause/play, 1 camera, 2 close. */
        fun glyph(c: Canvas, which: Int, cx: Float, cy: Float, s: Float, paused: Boolean, d: Float) {
            p.colorFilter = null
            p.color = Color.WHITE
            p.strokeCap = Paint.Cap.ROUND
            when (which) {
                0 -> {
                    p.style = Paint.Style.FILL
                    if (paused) {
                        c.drawPath(Path().apply {
                            moveTo(cx - s * 0.7f, cy - s); lineTo(cx + s, cy); lineTo(cx - s * 0.7f, cy + s); close()
                        }, p)
                    } else {
                        val bw = s * 0.6f
                        c.drawRoundRect(cx - s * 0.85f, cy - s, cx - s * 0.85f + bw, cy + s, bw / 3, bw / 3, p)
                        c.drawRoundRect(cx + s * 0.85f - bw, cy - s, cx + s * 0.85f, cy + s, bw / 3, bw / 3, p)
                    }
                }
                1 -> {
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 1.8f * d
                    c.drawRoundRect(cx - s * 1.15f, cy - s * 0.7f, cx + s * 1.15f, cy + s * 0.85f, s * 0.3f, s * 0.3f, p)
                    c.drawCircle(cx, cy + s * 0.08f, s * 0.42f, p)
                    p.style = Paint.Style.FILL
                    c.drawRect(cx - s * 0.45f, cy - s * 1.0f, cx + s * 0.45f, cy - s * 0.7f, p)
                }
                else -> {
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 2.2f * d
                    c.drawLine(cx - s * 0.8f, cy - s * 0.8f, cx + s * 0.8f, cy + s * 0.8f, p)
                    c.drawLine(cx + s * 0.8f, cy - s * 0.8f, cx - s * 0.8f, cy + s * 0.8f, p)
                }
            }
        }
    }
}

/** Three round buttons that pop out of the floating bubble: pause/resume, camera, close. */
class MenuView(ctx: Context) : View(ctx) {
    var paused = false
        set(v) { field = v; invalidate() }
    var pressed = -1
        set(v) { field = v; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    /** Which button a y position falls on (buttons are stacked top to bottom). */
    fun hit(y: Float) = (y / (height / 3f)).toInt().coerceIn(0, 2)

    override fun onDraw(c: Canvas) {
        val step = height / 3f
        val rad = minOf(width.toFloat(), step) / 2 - 3 * d
        for (i in 0 until 3) {
            val cx = width / 2f
            val cy = step * i + step / 2
            p.style = Paint.Style.FILL
            p.color = 0x33000000
            c.drawCircle(cx, cy + 1.5f * d, rad, p)
            p.color = when (i) { 2 -> BubbleView.RED; else -> if (paused && i == 0) BubbleView.GREY else BubbleView.BLUE }
            c.drawCircle(cx, cy, rad, p)
            if (pressed == i) { p.color = 0x40FFFFFF; c.drawCircle(cx, cy, rad, p) }
            BubbleView.glyph(c, i, cx, cy, rad * 0.36f, paused, d)
        }
    }
}

/** The ✕ target at the bottom of the screen: drop the bubble on it to turn Peek off. */
class CloseTargetView(ctx: Context) : View(ctx) {
    var hot = false
        set(v) {
            if (field == v) return
            field = v
            animate().scaleX(if (v) 1.25f else 1f).scaleY(if (v) 1.25f else 1f).setDuration(120).start()
            if (v) performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
            invalidate()
        }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val rad = minOf(width, height) / 2f / 1.3f
        p.style = Paint.Style.FILL
        p.color = if (hot) BubbleView.RED else 0xCC202124.toInt()
        c.drawCircle(cx, cy, rad, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.5f * d
        p.color = 0x66FFFFFF
        c.drawCircle(cx, cy, rad, p)
        BubbleView.glyph(c, 2, cx, cy, rad * 0.32f, false, d)
    }
}
