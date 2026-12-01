package com.peek

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * A small picture of the Settings screen you're about to open, with a pulsing ring on the exact
 * spot to tap. Shown in the setup card before you leave the app, so you know what to look for.
 */
class HintView(ctx: Context, private val kind: Kind, private val label: String,
               private val dark: Boolean) : View(ctx) {

    enum class Kind { SWITCH_GREY, MENU, SWITCH_ON, ROW }

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1400
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    private val screenBg get() = if (dark) 0xFF000000.toInt() else 0xFFF2F2F5.toInt()
    private val rowBg get() = if (dark) 0xFF1C1C1E.toInt() else 0xFFFFFFFF.toInt()
    private val ink get() = if (dark) 0xFFF2F2F2.toInt() else 0xFF1B1B1D.toInt()
    private val faint get() = if (dark) 0xFF8E8E93.toInt() else 0xFF8A8D93.toInt()
    private val brand = 0xFF1A73E8.toInt()
    private val ring = 0xFFF29900.toInt()

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onMeasure(w: Int, h: Int) {
        val height = (if (kind == Kind.MENU) 132 else 92) * d
        setMeasuredDimension(MeasureSpec.getSize(w), height.toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.style = Paint.Style.FILL
        p.color = screenBg
        c.drawRoundRect(0f, 0f, w, h, 16 * d, 16 * d, p)
        when (kind) {
            Kind.SWITCH_GREY, Kind.SWITCH_ON -> switchRow(c, w, h, kind == Kind.SWITCH_ON)
            Kind.MENU -> menu(c, w)
            Kind.ROW -> row(c, w, h)
        }
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false) {
        p.style = Paint.Style.FILL
        p.color = color
        p.textSize = size * d
        p.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        c.drawText(s, x, y, p)
    }

    /** Pulsing ring around a point: the "tap here". */
    private fun pulse(c: Canvas, cx: Float, cy: Float, r: Float) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f * d
        p.color = ring
        c.drawCircle(cx, cy, r, p)
        p.alpha = ((1 - t) * 200).toInt()
        c.drawCircle(cx, cy, r + t * 12 * d, p)
        p.alpha = 255
    }

    private fun badge(c: Canvas, n: String, cx: Float, cy: Float) {
        p.style = Paint.Style.FILL
        p.color = ring
        c.drawCircle(cx, cy, 9 * d, p)
        p.textAlign = Paint.Align.CENTER
        text(c, n, cx, cy + 4 * d, 11f, 0xFFFFFFFF.toInt(), bold = true)
        p.textAlign = Paint.Align.LEFT
    }

    private fun switchRow(c: Canvas, w: Float, h: Float, on: Boolean) {
        val m = 12 * d
        val row = RectF(m, h / 2 - 26 * d, w - m, h / 2 + 26 * d)
        p.style = Paint.Style.FILL
        p.color = rowBg
        c.drawRoundRect(row, 14 * d, 14 * d, p)
        text(c, label, row.left + 16 * d, row.centerY() + 6 * d, 16f, if (on) ink else faint, bold = true)
        // The switch.
        val sx = row.right - 52 * d; val sy = row.centerY()
        val track = RectF(sx, sy - 12 * d, sx + 38 * d, sy + 12 * d)
        p.color = if (on) brand else (if (dark) 0xFF3A3A3C.toInt() else 0xFFD5D6DA.toInt())
        c.drawRoundRect(track, 12 * d, 12 * d, p)
        p.color = if (on) 0xFFFFFFFF.toInt() else (if (dark) 0xFF636366.toInt() else 0xFFF4F4F6.toInt())
        c.drawCircle(if (on) track.right - 12 * d else track.left + 12 * d, sy, 9 * d, p)
        pulse(c, track.centerX(), sy, 24 * d)
    }

    private fun menu(c: Canvas, w: Float) {
        val m = 12 * d
        // Top bar of App info with ⋮ on the right.
        text(c, "‹  App info", m + 4 * d, 30 * d, 16f, ink, bold = true)
        val dotsX = w - m - 14 * d; val dotsY = 24 * d
        p.style = Paint.Style.FILL
        p.color = ink
        for (i in -1..1) c.drawCircle(dotsX, dotsY + i * 6 * d, 2.2f * d, p)
        badge(c, "1", dotsX - 26 * d, dotsY)
        if (t < 0.5f) pulse(c, dotsX, dotsY, 16 * d)

        // The menu that opens.
        val box = RectF(w - m - 210 * d, 46 * d, w - m, 122 * d)
        p.color = rowBg
        c.drawRoundRect(box, 14 * d, 14 * d, p)
        text(c, "Uninstall updates", box.left + 14 * d, box.top + 26 * d, 13.5f, faint)
        val hit = RectF(box.left + 6 * d, box.top + 38 * d, box.right - 6 * d, box.bottom - 6 * d)
        p.style = Paint.Style.FILL
        p.color = (ring and 0x00FFFFFF) or 0x33000000
        c.drawRoundRect(hit, 10 * d, 10 * d, p)
        text(c, "Allow restricted settings", box.left + 14 * d, hit.centerY() + 5 * d, 13.5f, ink, bold = true)
        badge(c, "2", box.left - 14 * d, hit.centerY())
        if (t >= 0.5f) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2.5f * d
            p.color = ring
            c.drawRoundRect(hit, 10 * d, 10 * d, p)
        }
    }

    private fun row(c: Canvas, w: Float, h: Float) {
        val m = 12 * d
        val row = RectF(m, h / 2 - 26 * d, w - m, h / 2 + 26 * d)
        p.style = Paint.Style.FILL
        p.color = rowBg
        c.drawRoundRect(row, 14 * d, 14 * d, p)
        text(c, label, row.left + 16 * d, row.centerY() - 2 * d, 15f, ink, bold = true)
        text(c, "Tap, then choose ${resources.getString(R.string.app_name)}", row.left + 16 * d,
            row.centerY() + 16 * d, 12.5f, faint)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f * d
        p.color = ring
        p.alpha = (155 + 100 * (1 - t)).toInt()
        c.drawRoundRect(row, 14 * d, 14 * d, p)
        p.alpha = 255
    }
}
