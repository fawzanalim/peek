package com.peek

import android.animation.TimeAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/**
 * Looping illustration for the intro: a phone showing a Chinese shopping app. The side button is
 * held, English fades in over each line (in each line's own colours), a finger scrolls (English
 * hides, then returns), then the finger taps ✕ on the edge tab.
 */
class DemoView(ctx: Context) : View(ctx) {

    private val d = resources.displayMetrics.density
    private val loopSec = 8.5f
    private var sec = 0f
    private var loop = 0
    private val anim = TimeAnimator().apply {
        setTimeListener { _, total, _ ->
            val s = total / 1000f
            loop = (s / loopSec).toInt()
            sec = s % loopSec
            invalidate()
        }
    }

    private class Row(val zh: String, val en: String, val bg: Int, val fg: Int, val banner: Boolean = false)

    private val rows = listOf(
        Row("双十二 年终大促", "Double 12 · Year-end sale", 0xFFFF5000.toInt(), Color.WHITE, banner = true),
        Row("今日下单 明天送达", "Order today, arrives tomorrow", Color.WHITE, 0xFF222222.toInt()),
        Row("满99减10 店铺券", "¥10 off ¥99 · Store coupon", 0xFFFFECEC.toInt(), 0xFFE0262B.toInt()),
        Row("限时特价 全场包邮", "Flash sale · Free shipping", Color.WHITE, 0xFF222222.toInt()),
        Row("新品上市 买一送一", "New in · Buy 1 get 1 free", 0xFFFFF3DD.toInt(), 0xFFB25E00.toInt()),
        Row("加入购物车", "Add to cart", 0xFFFF5000.toInt(), Color.WHITE),
    )
    private val thumbs = intArrayOf(0xFFFFD8C2.toInt(), 0xFFCDE3FF.toInt(), 0xFFD7F2DA.toInt(),
        0xFFF2D7F0.toInt(), 0xFFFFF0B8.toInt(), 0xFFD9D9F5.toInt())

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bold = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    private fun seg(a: Float, b: Float) = ((sec - a) / (b - a)).coerceIn(0f, 1f)
    private fun ease(x: Float) = x * x * (3 - 2 * x)
    private fun withAlpha(c: Int, a: Float) = Color.argb((Color.alpha(c) * a).toInt(), Color.red(c), Color.green(c), Color.blue(c))

    /** How visible the English is (per row, so it appears in a quick cascade). */
    private fun en(i: Int): Float = when {
        sec < 4.3f -> ease(seg(1.7f + i * 0.1f, 1.95f + i * 0.1f))
        sec < 5.35f -> 0f
        sec < 7.0f -> ease(seg(5.35f, 5.55f))
        else -> 1f - seg(7.0f, 7.2f)
    }

    override fun onDraw(c: Canvas) {
        val W = width.toFloat(); val H = height.toFloat()
        val ph = H * 0.96f
        val pw = minOf(W * 0.66f, ph * 0.49f)
        val px = (W - pw) / 2; val py = (H - ph) / 2

        // phone body + side button
        fill.color = 0xFF1C1C1E.toInt()
        c.drawRoundRect(px, py, px + pw, py + ph, pw * 0.13f, pw * 0.13f, fill)
        val press = ease(seg(0.9f, 1.05f)) - ease(seg(1.45f, 1.6f))
        val sbx = px + pw; val sby = py + ph * 0.28f; val sbh = ph * 0.09f
        fill.color = blend(0xFF48484A.toInt(), 0xFF1A73E8.toInt(), press)
        c.drawRoundRect(sbx - 1.5f * d * press, sby, sbx + 3 * d - 1.5f * d * press, sby + sbh, 2 * d, 2 * d, fill)
        if (sec in 0.9f..2.0f) {
            val rp = seg(0.9f, 2.0f)
            stroke.color = withAlpha(0xFF1A73E8.toInt(), 1 - rp)
            stroke.strokeWidth = 2 * d
            c.drawCircle(sbx + 1.5f * d, sby + sbh / 2, 6 * d + rp * 26 * d, stroke)
        }

        // screen
        val ins = pw * 0.035f
        val sx = px + ins; val sy = py + ins; val sw = pw - 2 * ins; val sh = ph - 2 * ins
        val clip = Path().apply { addRoundRect(RectF(sx, sy, sx + sw, sy + sh), pw * 0.1f, pw * 0.1f, Path.Direction.CW) }
        c.save()
        c.clipPath(clip)
        fill.color = 0xFFF2F3F5.toInt()
        c.drawRect(sx, sy, sx + sw, sy + sh, fill)

        val gap = sh * 0.022f
        val hh = sh * 0.12f
        val rowH = sh * 0.155f
        val scroll = ease(seg(4.35f, 5.1f)) * (rowH + gap)

        // list (drawn first so the header sits on top while scrolling)
        for (i in 0 until 7) {
            val row = rows[(loop + i) % rows.size]
            val y = sy + hh + gap + i * (rowH + gap) - scroll
            if (y > sy + sh) break
            val a = en(i)
            if (row.banner) {
                fill.color = row.bg
                c.drawRoundRect(sx + gap, y, sx + sw - gap, y + rowH, 8 * d, 8 * d, fill)
                val tx = sx + gap * 3; val tw = sw - gap * 6
                val ty = y + rowH * 0.3f; val th = rowH * 0.4f
                line(c, row.zh, tx, ty, tw, th, row.fg, 1f, true)
                if (a > 0) {
                    fill.color = withAlpha(row.bg, a)
                    c.drawRect(tx - 2 * d, ty - 2 * d, tx + tw + 2 * d, ty + th + 2 * d, fill)
                    line(c, row.en, tx, ty, tw, th, row.fg, a, true)
                }
                continue
            }
            fill.color = Color.WHITE
            c.drawRoundRect(sx + gap, y, sx + sw - gap, y + rowH, 8 * d, 8 * d, fill)
            fill.color = thumbs[(loop + i) % thumbs.size]
            val th0 = rowH - gap * 2
            c.drawRoundRect(sx + gap * 2, y + gap, sx + gap * 2 + th0, y + gap + th0, 6 * d, 6 * d, fill)
            val tx = sx + gap * 3 + th0
            val tw = sw - (tx - sx) - gap * 2.5f
            val ty = y + rowH * 0.18f; val tht = rowH * 0.3f
            fill.color = row.bg
            c.drawRoundRect(tx - 2 * d, ty - 1 * d, tx + tw, ty + tht + 1 * d, 4 * d, 4 * d, fill)
            line(c, row.zh, tx, ty, tw, tht, row.fg, 1f, false)
            if (a > 0) {
                fill.color = withAlpha(row.bg, a)
                c.drawRoundRect(tx - 2 * d, ty - 1 * d, tx + tw, ty + tht + 1 * d, 4 * d, 4 * d, fill)
                line(c, row.en, tx, ty, tw, tht, row.fg, a, false)
            }
            line(c, "¥" + (19 + (loop + i) % 6 * 10) + ".9", tx, y + rowH * 0.58f, tw * 0.5f, rowH * 0.26f,
                0xFFE0262B.toInt(), 1f, true)
        }

        // header with search box
        fill.color = 0xFFFF5000.toInt()
        c.drawRect(sx, sy, sx + sw, sy + hh, fill)
        fill.color = Color.WHITE
        val bx = sx + gap * 2; val by = sy + hh * 0.38f; val bw = sw - gap * 4; val bh = hh * 0.46f
        c.drawRoundRect(bx, by, bx + bw, by + bh, bh / 2, bh / 2, fill)
        line(c, "搜索宝贝", bx + bh * 0.6f, by + bh * 0.2f, bw * 0.6f, bh * 0.6f, 0xFF8A8A8A.toInt(), 1f, false)
        val ha = en(-1)
        if (ha > 0) {
            fill.color = withAlpha(Color.WHITE, ha)
            c.drawRect(bx + bh * 0.5f, by + bh * 0.12f, bx + bw * 0.72f, by + bh * 0.88f, fill)
            line(c, "Search items", bx + bh * 0.6f, by + bh * 0.2f, bw * 0.6f, bh * 0.6f, 0xFF8A8A8A.toInt(), ha, false)
        }

        // edge tab
        val tabIn = ease(seg(1.55f, 1.95f)) - ease(seg(7.2f, 7.6f))
        if (tabIn > 0) {
            val tw = sw * 0.085f; val tabH = tw * 3.6f
            val tx = sx + sw - tw * tabIn
            val ty = sy + sh * 0.5f - tabH / 2
            BubbleView.draw(c, RectF(tx, ty, tx + tw, ty + tabH), false,
                if (sec in 6.75f..7.05f) 2 else -1, d * 0.5f)
        }
        c.restore()

        // finger: swipe up, then tap ✕
        val swipe = seg(4.15f, 4.3f) - seg(5.0f, 5.2f)
        if (swipe > 0) finger(c, sx + sw * 0.45f, sy + sh * (0.78f - 0.3f * ease(seg(4.3f, 5.05f))), swipe)
        val tap = seg(6.45f, 6.65f) - seg(7.05f, 7.25f)
        if (tap > 0) {
            val tw = sw * 0.085f; val tabH = tw * 3.6f
            finger(c, sx + sw - tw * 0.5f, sy + sh * 0.5f + tabH / 3, tap)
        }
    }

    private fun finger(c: Canvas, x: Float, y: Float, a: Float) {
        fill.color = withAlpha(0x55000000, a)
        c.drawCircle(x, y, 13 * d, fill)
        stroke.color = withAlpha(Color.WHITE, a)
        stroke.strokeWidth = 2 * d
        c.drawCircle(x, y, 13 * d, stroke)
    }

    /** Draws one line of text shrunk to fit the box, vertically centred. */
    private fun line(c: Canvas, s: String, x: Float, y: Float, w: Float, h: Float, color: Int, a: Float, b: Boolean) {
        text.typeface = if (b) bold else Typeface.DEFAULT
        text.color = withAlpha(color, a)
        var size = h * 0.85f
        text.textSize = size
        while (text.measureText(s) > w && size > 5 * d) { size *= 0.92f; text.textSize = size }
        val fm = text.fontMetrics
        c.drawText(s, x, y + h / 2 - (fm.ascent + fm.descent) / 2, text)
    }

    private fun blend(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())
}
