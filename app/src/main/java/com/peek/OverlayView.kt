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
    var misses = 0          // scans in a row that didn't find it again (OCR only)
    var bg: Int = 0xFFF4F4F6.toInt()
    var fg: Int = 0xFF111111.toInt()
}

/**
 * Paints English over a box in the box's own background and text colours, like Lens.
 *
 * Like Lens, the English always stays inside the box the Chinese used. The font is as big as
 * the box allows: on one line it's limited by the box's height or width, whichever runs out
 * first; for longer text it wraps inside the box if that allows a bigger size. The size changes
 * from box to box, so the page keeps its original layout instead of spilling over.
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
    @Suppress("UNUSED_PARAMETER")
    fun drawAll(c: Canvas, items: List<Item>, boxes: List<RectF>, bounds: RectF, d: Float) {
        for (i in items.indices) {
            val en = items[i].en ?: continue
            draw(c, boxes[i], en, items[i].bg, items[i].fg, d)
        }
    }

    private fun build(text: String, avail: Int, maxLines: Int = Int.MAX_VALUE) =
        StaticLayout.Builder.obtain(text, 0, text.length, tp, avail)
            .setIncludePad(false).setLineSpacing(0f, 0.92f)
            .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).build()

    /** Biggest size (binary search) at which [text], wrapped to [w], is no taller than [h]. */
    private fun wrapSize(text: String, w: Int, h: Float, lo: Float, hi: Float): Float {
        var a = lo; var b = hi
        repeat(9) {
            val m = (a + b) / 2
            tp.textSize = m
            if (build(text, w).height <= h) a = m else b = m
        }
        return a
    }

    private fun draw(c: Canvas, r: RectF, text: String, bgColor: Int, fgColor: Int, d: Float) {
        val w = r.width(); val h = r.height()
        if (w < 3 || h < 3) return
        val pad = minOf(1.5f * d, w * 0.04f)
        val avail = (w - 2 * pad).toInt().coerceAtLeast(1)
        val minSize = 5f * d
        // The Chinese line's own height caps the size; tall boxes are several lines, not one huge one.
        val cap = minOf(h * 0.78f, 22f * d)

        // One line: the smaller of "fills the height" and "fills the width".
        tp.textSize = 100f
        val oneLine = minOf(cap, 100f * avail / tp.measureText(text).coerceAtLeast(1f))
        // Wrapped inside the box: only worth it when it gives a bigger font.
        val wrapped = if (h >= 2.2f * oneLine) wrapSize(text, avail, h, minSize, cap) else 0f
        val wrap = wrapped > oneLine * 1.15f
        val size = maxOf(if (wrap) wrapped else oneLine, minSize)

        tp.textSize = size
        val lines = if (wrap || oneLine < minSize) (h / (tp.fontSpacing * 0.92f)).toInt().coerceAtLeast(1) else 1
        val l = build(text, avail, lines)

        bg.color = bgColor
        c.drawRoundRect(r, 2.5f * d, 2.5f * d, bg)
        tp.color = fgColor
        c.save()
        c.clipRect(r)
        val textW = (0 until l.lineCount).maxOfOrNull { l.getLineWidth(it) } ?: 0f
        val dx = if (l.lineCount == 1) maxOf(pad, (w - textW) / 2) else pad
        c.translate(r.left + dx, r.top + maxOf(0f, (h - l.height) / 2))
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
