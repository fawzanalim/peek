package com.peek

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.hypot

/**
 * The on-screen control, in its own windows above everything:
 *  - Docked: a tab on the left or right edge. Tap a section, drag it up/down, or hold it to pop
 *    it off the edge as a round bubble.
 *  - Floating: a round bubble you can drag anywhere. Tap it for pause / camera / close. Drop it
 *    near either edge to dock it there, or on the ✕ at the bottom to turn Peek off.
 */
class Floater(
    private val ctx: Context,
    private val onPause: () -> Unit,
    private val onCamera: () -> Unit,
    private val onClose: () -> Unit,
    private val onOutside: () -> Unit,
) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val prefs = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    private val tabW = dp(36)
    private val tabH = dp(132)
    private val ball = dp(58)
    private val btn = dp(52)
    private val targetSize = dp(84)

    private var bubble: BubbleView? = null
    private var menu: MenuView? = null
    private var target: CloseTargetView? = null
    private val lp = params(tabW, tabH, touchable = true)

    var paused = false
        set(v) { field = v; bubble?.paused = v; menu?.paused = v }

    private val screen: Rect get() = wm.currentWindowMetrics.bounds

    private fun params(w: Int, h: Int, touchable: Boolean) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            (if (touchable) WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
             else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    // ---- show / hide ------------------------------------------------------------------------------

    fun show() {
        if (bubble != null) return
        val v = BubbleView(ctx)
        v.paused = paused
        bubble = v
        if (prefs.getString("mode", "tab") == "float") placeFloat(prefs.getInt("fx", -1), prefs.getInt("fy", -1))
        else placeTab(prefs.getString("side", "R") == "L", savedTabY())
        v.setOnTouchListener(Touch())
        wm.addView(v, lp)
    }

    fun hide() {
        hideMenu()
        hideTarget()
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null
    }

    private fun savedTabY(): Int {
        if (prefs.contains("tabY")) return prefs.getInt("tabY", 0)
        // Older versions kept the tab centred with an offset.
        return screen.height() / 2 + prefs.getInt("bubbleY", 0) - tabH / 2
    }

    private fun placeTab(left: Boolean, y: Int) {
        val s = screen
        lp.width = tabW; lp.height = tabH
        lp.x = if (left) 0 else s.width() - tabW
        lp.y = y.coerceIn(dp(48), s.height() - tabH - dp(48))
        bubble?.apply { round = false; this.left = left }
    }

    private fun placeFloat(x: Int, y: Int) {
        val s = screen
        lp.width = ball; lp.height = ball
        lp.x = if (x < 0) s.width() - ball - dp(12) else x.coerceIn(0, s.width() - ball)
        lp.y = if (y < 0) s.height() / 2 else y.coerceIn(dp(24), s.height() - ball - dp(24))
        bubble?.round = true
    }

    private fun relayout() { bubble?.let { runCatching { wm.updateViewLayout(it, lp) } } }

    /** After a rotation: the screen's width changed, so put the tab back on its edge (or keep the
     *  bubble on screen) using the new size. */
    fun reposition() {
        hideMenu()
        hideTarget()
        val v = bubble ?: return
        val s = screen
        if (v.round) {
            placeFloat(lp.x.coerceAtMost(s.width() - ball), lp.y.coerceAtMost(s.height() - ball))
        } else {
            // Same spot down the side, as a share of the height.
            val frac = prefs.getFloat("tabFrac", -1f)
            val y = if (frac >= 0) (frac * s.height()).toInt() else lp.y
            placeTab(v.left, y)
        }
        relayout()
    }

    private fun saveTab() = prefs.edit().putString("mode", "tab")
        .putString("side", if (bubble?.left == true) "L" else "R").putInt("tabY", lp.y)
        .putFloat("tabFrac", lp.y.toFloat() / screen.height()).apply()

    private fun saveFloat() = prefs.edit().putString("mode", "float").putInt("fx", lp.x).putInt("fy", lp.y).apply()

    // ---- menu (tap the bubble) ----------------------------------------------------------------------

    // A tap on the bubble while the menu is open first closes the menu (as an outside touch);
    // without this the same tap would reopen it straight away.
    private var menuClosedAt = 0L

    private fun toggleMenu() {
        when {
            menu != null -> hideMenu()
            SystemClock.uptimeMillis() - menuClosedAt > 300 -> showMenu()
        }
    }

    private fun showMenu() {
        val s = screen
        val m = MenuView(ctx).apply { paused = this@Floater.paused }
        val mlp = params(btn, btn * 3 + dp(8), touchable = true)
        val onRight = lp.x + ball / 2 > s.width() / 2
        mlp.x = if (onRight) lp.x - btn - dp(10) else lp.x + ball + dp(10)
        mlp.y = (lp.y + ball / 2 - mlp.height / 2).coerceIn(dp(24), s.height() - mlp.height - dp(24))
        m.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> { hideMenu(); menuClosedAt = SystemClock.uptimeMillis() }
                MotionEvent.ACTION_DOWN -> m.pressed = m.hit(e.y)
                MotionEvent.ACTION_CANCEL -> m.pressed = -1
                MotionEvent.ACTION_UP -> {
                    val i = m.hit(e.y)
                    m.pressed = -1
                    hideMenu()
                    when (i) { 0 -> onPause(); 1 -> onCamera(); else -> handler.post { onClose() } }
                }
            }
            true
        }
        m.alpha = 0f; m.scaleX = 0.6f; m.scaleY = 0.6f
        wm.addView(m, mlp)
        m.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140).start()
        menu = m
    }

    private fun hideMenu() {
        menu?.let { runCatching { wm.removeView(it) } }
        menu = null
    }

    // ---- close target (drag to the bottom) ----------------------------------------------------------

    private fun targetCenter(): Pair<Int, Int> {
        val s = screen
        return s.width() / 2 to s.height() - dp(130)
    }

    private fun showTarget() {
        if (target != null) return
        val t = CloseTargetView(ctx)
        val tlp = params(targetSize, targetSize, touchable = false)
        val (cx, cy) = targetCenter()
        tlp.x = cx - targetSize / 2; tlp.y = cy - targetSize / 2
        t.alpha = 0f
        t.translationY = dp(40).toFloat()
        wm.addView(t, tlp)
        t.animate().alpha(1f).translationY(0f).setDuration(160).start()
        target = t
    }

    private fun hideTarget() {
        target?.let { runCatching { wm.removeView(it) } }
        target = null
    }

    // ---- touch --------------------------------------------------------------------------------------

    private inner class Touch : View.OnTouchListener {
        private var downX = 0f; private var downY = 0f
        private var lastX = 0f; private var lastY = 0f
        private var startX = 0; private var startY = 0
        private var dragging = false
        private var justHeld = false        // became a bubble and hasn't been moved since
        private var hot = false
        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()
        private val holdMs = ViewConfiguration.getLongPressTimeout().toLong()

        /** Holding the tab pops it off the edge as a bubble under the finger, still being dragged. */
        private val hold = Runnable {
            val v = bubble ?: return@Runnable
            if (v.round || dragging) return@Runnable
            v.pressed = -1
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            // Pops out a little way from the edge so letting go doesn't dock it straight back.
            val s = screen
            placeFloat((lastX - ball / 2).toInt().coerceIn(dp(28), s.width() - ball - dp(28)),
                (lastY - ball / 2).toInt())
            relayout()
            startX = lp.x; startY = lp.y
            downX = lastX; downY = lastY
            dragging = true
            justHeld = true
            showTarget()
        }

        override fun onTouch(view: View, e: MotionEvent): Boolean {
            val v = bubble ?: return false
            when (e.actionMasked) {
                // Only hides the translation. The menu closes itself on outside touches; closing it
                // from here too would pull it away mid-tap.
                MotionEvent.ACTION_OUTSIDE -> onOutside()
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; lastX = downX; lastY = downY
                    startX = lp.x; startY = lp.y
                    dragging = false; hot = false
                    v.pressed = if (v.round) 0 else BubbleView.section(e.y, v.height)
                    if (!v.round) handler.postDelayed(hold, holdMs)
                }
                MotionEvent.ACTION_MOVE -> {
                    lastX = e.rawX; lastY = e.rawY
                    val dx = lastX - downX; val dy = lastY - downY
                    if (justHeld && hypot(dx, dy) > slop) justHeld = false
                    if (!dragging && hypot(dx, dy) > slop) {
                        dragging = true
                        handler.removeCallbacks(hold)
                        v.pressed = -1
                        hideMenu()
                        if (v.round) showTarget()
                    }
                    if (!dragging) return true
                    if (!v.round) {
                        lp.y = (startY + dy.toInt()).coerceIn(dp(48), screen.height() - tabH - dp(48))
                    } else {
                        val (tx, ty) = targetCenter()
                        val cx = startX + dx + ball / 2; val cy = startY + dy + ball / 2
                        hot = hypot(cx - tx, cy - ty) < dp(90)
                        target?.hot = hot
                        if (hot) { lp.x = tx - ball / 2; lp.y = ty - ball / 2 }    // snaps onto the ✕
                        else { lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt() }
                    }
                    relayout()
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(hold)
                    val tapped = !dragging
                    val section = BubbleView.section(e.y, v.height)
                    v.pressed = -1
                    if (v.round) {
                        hideTarget()
                        when {
                            tapped -> toggleMenu()
                            hot -> handler.post { onClose() }
                            justHeld -> saveFloat()
                            lp.x < dp(20) -> { placeTab(true, lp.y + ball / 2 - tabH / 2); relayout(); saveTab() }
                            lp.x + ball > screen.width() - dp(20) -> {
                                placeTab(false, lp.y + ball / 2 - tabH / 2); relayout(); saveTab()
                            }
                            else -> {
                                placeFloat(lp.x, lp.y); relayout(); saveFloat()
                            }
                        }
                    } else if (tapped) {
                        when (section) {
                            0 -> onPause()
                            1 -> onCamera()
                            else -> handler.post { onClose() }
                        }
                    } else saveTab()
                    dragging = false
                    justHeld = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(hold)
                    v.pressed = -1
                    hideTarget()
                    dragging = false
                }
            }
            return true
        }
    }
}

