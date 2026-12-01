package com.peek

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import kotlin.math.abs

internal val CJK = Regex("[\\u4e00-\\u9fff]")

/** One piece of Chinese on screen (or in a photo) and how to paint its English. */
class Item(val rect: Rect, val zh: String, val window: Int = 0, val ocr: Boolean = false) {
    var en: String? = null
    var bg: Int = 0xFFF4F4F6.toInt()
    var fg: Int = 0xFF111111.toInt()
}

/**
 * Paints English over a box in the box's own background and text colours, like Lens.
 *
 * English usually needs more room than the Chinese it replaces. It is first shrunk to fit the
 * box; if it still doesn't fit it may spill into empty space to the right or below, but never
 * onto a neighbouring box, so labels no longer pile on top of each other.
 */
object Label {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    /** Drops boxes that mostly cover another one: the same text found twice (screen text and
     *  the picture reader, or a container and its own label). Screen text wins over OCR. */
    fun dedupe(items: List<Item>): List<Item> {
        fun area(r: Rect) = r.width().toLong() * r.height()
        val order = items.sortedWith(compareBy<Item> { it.ocr }.thenByDescending { area(it.rect) })
        val kept = ArrayList<Item>()
        val tmp = Rect()
        for (cand in order) {
            val clash = kept.any { k ->
                tmp.setIntersect(k.rect, cand.rect) &&
                    area(tmp) > 0.6 * minOf(area(k.rect), area(cand.rect))
            }
            if (!clash) kept.add(cand)
        }
        return kept
    }

    /** Draws every item. [boxes] are the items' rectangles in canvas coordinates. */
    fun drawAll(c: Canvas, items: List<Item>, boxes: List<RectF>, bounds: RectF, d: Float) {
        for (i in items.indices) {
            val en = items[i].en ?: continue
            val r = boxes[i]
            // How far this label may grow before it would touch another box.
            var maxR = minOf(bounds.right, r.right + r.width())
            var maxB = minOf(bounds.bottom, r.bottom + r.height() * 1.5f)
            for (j in boxes.indices) {
                if (j == i) continue
                val o = boxes[j]
                val sideBySide = o.top < r.bottom && o.bottom > r.top
                val stacked = o.left < r.right && o.right > r.left
                if (sideBySide && o.left >= r.centerX()) maxR = minOf(maxR, maxOf(o.left, r.right))
                if (stacked && o.top >= r.centerY()) maxB = minOf(maxB, maxOf(o.top, r.bottom))
            }
            maxR = maxOf(maxR, r.right)
            maxB = maxOf(maxB, r.bottom)
            val corner = RectF(r.right, r.bottom, maxR, maxB)
            val cornerFree = corner.width() <= 0f || corner.height() <= 0f ||
                boxes.indices.none { j -> j != i && RectF.intersects(boxes[j], corner) }
            draw(c, r, maxR, if (cornerFree) maxB else r.bottom, maxB, en, items[i].bg, items[i].fg, d)
        }
    }

    private fun build(text: String, avail: Int) =
        StaticLayout.Builder.obtain(text, 0, text.length, tp, avail)
            .setIncludePad(false).setLineSpacing(0f, 0.95f).build()

    private fun fit(text: String, w: Float, h: Float, start: Float, min: Float, pad: Float): StaticLayout? {
        val avail = (w - 2 * pad).toInt()
        if (avail < 1) return null
        var size = start
        while (true) {
            tp.textSize = size
            val l = build(text, avail)
            if (l.height <= h) return l
            if (size <= min) return null
            size = maxOf(min, size * 0.9f)
        }
    }

    /**
     * [r] is the Chinese box. The label may widen to [maxR], grow down to [maxB] at its own width,
     * and grow both ways only down to [maxBWide] (that corner was checked for other boxes).
     */
    private fun draw(c: Canvas, r: RectF, maxR: Float, maxBWide: Float, maxB: Float,
                     text: String, bgColor: Int, fgColor: Int, d: Float) {
        val w = r.width(); val h = r.height()
        if (w < 2 || h < 2) return
        val pad = minOf(2 * d, w * 0.05f)
        val start = minOf(h * 0.62f, 20 * d).coerceAtLeast(7 * d)
        val wide = maxR - r.left
        val tall = maxB - r.top
        val both = maxBWide - r.top
        val tries = listOf(w to h, wide to h, w to tall, wide to both)

        var layout: StaticLayout? = null
        var room = w to h
        search@ for (min in floatArrayOf(minOf(start, 9 * d), 6.5f * d)) {
            for (t in tries) {
                val l = fit(text, t.first, t.second, start, min, pad)
                if (l != null) { layout = l; room = t; break@search }
            }
        }
        if (layout == null) {
            // Still too long: the biggest free area, smallest size, cut short with an ellipsis.
            room = wide to both
            tp.textSize = 6.5f * d
            val avail = (room.first - 2 * pad).toInt().coerceAtLeast(1)
            val probe = build(text, avail)
            val lineH = probe.height / probe.lineCount.coerceAtLeast(1)
            val lines = (room.second / lineH.coerceAtLeast(1)).toInt().coerceAtLeast(1)
            layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, avail)
                .setIncludePad(false).setLineSpacing(0f, 0.95f)
                .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build()
        }
        val l = layout!!
        var textW = 0f
        for (i in 0 until l.lineCount) textW = maxOf(textW, l.getLineWidth(i))
        val boxW = minOf(room.first, maxOf(w, textW + 2 * pad + 1))
        val boxH = minOf(room.second, maxOf(h, l.height.toFloat()))

        bg.color = bgColor
        c.drawRoundRect(r.left, r.top, r.left + boxW, r.top + boxH, 3 * d, 3 * d, bg)
        tp.color = fgColor
        c.save()
        c.clipRect(r.left, r.top, r.left + boxW, r.top + boxH)
        c.translate(r.left + pad, r.top + maxOf(0f, (boxH - l.height) / 2))
        l.draw(c)
        c.restore()
    }
}

/** Reads a box's background colour (its border) and text colour (what stands out inside it). */
object Colors {
    fun sample(b: Bitmap, r: Rect): Pair<Int, Int>? {
        val l = r.left.coerceIn(0, b.width - 1)
        val t = r.top.coerceIn(0, b.height - 1)
        val rr = (r.right - 1).coerceIn(0, b.width - 1)
        val bb = (r.bottom - 1).coerceIn(0, b.height - 1)
        if (rr - l < 4 || bb - t < 4) return null

        val ring = IntArray(48)
        var n = 0
        for (i in 0 until 12) {
            val x = l + (rr - l) * i / 11
            ring[n++] = b.getPixel(x, t + 1)
            ring[n++] = b.getPixel(x, bb - 1)
            val y = t + (bb - t) * i / 11
            ring[n++] = b.getPixel(l + 1, y)
            ring[n++] = b.getPixel(rr - 1, y)
        }
        val counts = HashMap<Int, Int>()
        for (p in ring) { val q = quant(p); counts[q] = (counts[q] ?: 0) + 1 }
        val bgQ = counts.entries.maxByOrNull { it.value }!!.key
        var rs = 0; var gs = 0; var bs = 0; var k = 0
        for (p in ring) if (quant(p) == bgQ) {
            rs += Color.red(p); gs += Color.green(p); bs += Color.blue(p); k++
        }
        val bg = Color.rgb(rs / k, gs / k, bs / k)

        val inner = ArrayList<Int>()
        var best = 0
        for (gy in 1..5) for (gx in 1..23) {
            val p = b.getPixel(l + (rr - l) * gx / 24, t + (bb - t) * gy / 6)
            val dd = dist(p, bg)
            if (dd > 60) inner.add(p)
            if (dd > best) best = dd
        }
        var fg = contrast(bg)
        val strong = inner.filter { dist(it, bg) >= best * 0.7 }
        if (strong.isNotEmpty()) {
            fg = Color.rgb(strong.sumOf { Color.red(it) } / strong.size,
                strong.sumOf { Color.green(it) } / strong.size,
                strong.sumOf { Color.blue(it) } / strong.size)
        }
        if (ratio(fg, bg) < 3.0) fg = contrast(bg)
        return bg to fg
    }

    fun contrast(bg: Int) = if (lum(bg) > 0.4) 0xFF111111.toInt() else Color.WHITE

    private fun quant(p: Int) =
        ((Color.red(p) shr 4) shl 8) or ((Color.green(p) shr 4) shl 4) or (Color.blue(p) shr 4)

    private fun dist(a: Int, b: Int) = abs(Color.red(a) - Color.red(b)) +
        abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))

    private fun lum(c: Int): Double {
        fun ch(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c))
    }

    private fun ratio(a: Int, b: Int): Double {
        val la = lum(a); val lb = lum(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }
}

/** Full-screen, touch-through layer that paints English over each Chinese text box. */
class OverlayView(ctx: Context) : View(ctx) {

    var items: List<Item> = emptyList()
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val loc = IntArray(2)

    override fun onDraw(c: Canvas) {
        getLocationOnScreen(loc)
        val boxes = items.map {
            RectF((it.rect.left - loc[0]).toFloat(), (it.rect.top - loc[1]).toFloat(),
                (it.rect.right - loc[0]).toFloat(), (it.rect.bottom - loc[1]).toFloat())
        }
        Label.drawAll(c, items, boxes, RectF(0f, 0f, width.toFloat(), height.toFloat()), d)
    }
}
