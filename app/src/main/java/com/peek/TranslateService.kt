package com.peek

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Region
import android.hardware.display.DisplayManager
import android.util.Log
import android.view.Display
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions

/**
 * Lens-style live translation. Each time the screen settles:
 *   1. read the real text Android exposes (instant),
 *   2. screenshot the app window and OCR it (text inside images),
 *   3. sample each box's background/text colour from the screenshot,
 *   4. translate anything not cached,
 * then draw everything in one go. Touching or scrolling hides it at once.
 */
class TranslateService : AccessibilityService() {

    companion object {
        var instance: TranslateService? = null
        var enabled = false
        var paused = false

        fun newTranslator(): Translator = Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.CHINESE)
                .setTargetLanguage(TranslateLanguage.ENGLISH)
                .build()
        )

        /** Start/stop. Returns false if screen access isn't turned on yet. */
        fun setOn(on: Boolean): Boolean {
            val s = instance ?: return false
            enabled = on
            paused = false
            if (on) s.screenOff = false     // started by the user, so the phone is clearly unlocked
            s.prefs.edit().putBoolean("on", on).apply()
            s.stateChanged()
            runCatching {
                TileService.requestListeningState(s, ComponentName(s, ToggleTile::class.java))
            }
            return true
        }

        /** Side button: translate if it isn't, otherwise pause (the tab stays, ready to resume). */
        fun toggle(): Boolean {
            val s = instance ?: return false
            if (!enabled || paused) return setOn(true)
            s.togglePause()
            return true
        }

        private const val EVENTS = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
            AccessibilityEvent.TYPE_VIEW_SCROLLED or
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED

        private const val TAG = "Peek"
        private const val MAX_ITEMS = 150
        private const val MOVE_SETTLE_MS = 160L
        private const val CONTENT_SETTLE_MS = 400L
        private const val MIN_SCAN_GAP_MS = 900L
        private const val SHOT_GAP_MS = 340L     // Android limits screenshot rate
        private const val TRANSLATE_WAIT_MS = 1500L
    }

    private lateinit var wm: WindowManager
    private lateinit var overlay: OverlayView
    private lateinit var translator: Translator
    private lateinit var recognizer: TextRecognizer
    private lateinit var cache: Cache
    private val handler = Handler(Looper.getMainLooper())
    private val inFlight = HashMap<String, Task<String>>()

    private lateinit var floater: Floater
    private var cameraUp = false
    private var locked = false          // lock screen showing: nothing is translated or drawn
    val prefs by lazy { getSharedPreferences("p", MODE_PRIVATE) }

    /** Set when the screen goes off, cleared only by a real unlock. Samsung's keyguard checks
     *  alone weren't enough: Peek kept translating the lock screen. */
    var screenOff = false
    private val lockWatcher = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            Log.d(TAG, "lock broadcast ${i.action}")
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> screenOff = true
                Intent.ACTION_USER_PRESENT -> screenOff = false
                // No lock screen at all (lock type None): there's no unlock broadcast.
                Intent.ACTION_SCREEN_ON -> if (!keyguard.isKeyguardLocked) screenOff = false
            }
            checkLock()
        }
    }
    /** A second, independent signal: the display itself turning off (or into Always On Display). */
    private val displayWatcher = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) {
            if (id != Display.DEFAULT_DISPLAY) return
            val st = getSystemService(DisplayManager::class.java).getDisplay(id)?.state ?: return
            if (st != Display.STATE_ON) { Log.d(TAG, "display state $st"); screenOff = true }
            checkLock()
        }
    }
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }

    private fun lockedNow() = screenOff || keyguard.isKeyguardLocked || !power.isInteractive

    /** Locking pauses Peek. After unlocking, the tab comes back paused; tap it to resume. */
    private fun checkLock() {
        val now = lockedNow()
        if (now == locked) return
        locked = now
        Log.d(TAG, "locked=$now")
        if (now && enabled) paused = true
        stateChanged()
    }

    /** Only listen to the screen while actually translating, so a paused or idle Peek costs
     *  nothing: Android stops sending it events altogether. */
    private var listening: Boolean? = null
    private fun listen(on: Boolean) {
        if (listening == on) return
        val info = serviceInfo ?: return
        info.eventTypes = if (on) EVENTS else 0
        serviceInfo = info
        listening = on
    }
    private var gen = 0                 // bumps whenever the screen moves; stale work is dropped
    private var queued = false
    private val scanTask = Runnable { queued = false; scan() }
    private var scanning = false
    private var rescan = false
    private var lastShot = 0L
    private var lastScanEnd = 0L
    private var moved = false           // scrolled or switched screens since last draw
    private var shown: List<Item> = emptyList()
    private var shownKey = ""
    private var shownA11yKey = ""
    private var shownWindow = -1

    private val active get() = enabled && !paused && !cameraUp && !locked && !lockedNow()

    override fun onServiceConnected() {
        instance = this
        cache = Cache.of(this)
        translator = newTranslator()
        translator.downloadModelIfNeeded(DownloadConditions.Builder().build())
        recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        overlay = OverlayView(this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        wm.addView(overlay, lp)
        floater = Floater(this,
            onPause = { togglePause() },
            onCamera = { openCamera() },
            onClose = { setOn(false) },
            onOutside = { touched() })
        locked = lockedNow()
        registerReceiver(lockWatcher, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        getSystemService(DisplayManager::class.java).registerDisplayListener(displayWatcher, handler)
        // Left on last time (e.g. before a reboot): bring the tab back, paused.
        if (!enabled && prefs.getBoolean("on", false)) { enabled = true; paused = true }
        stateChanged()
    }

    // ---- on / off / pause / camera -----------------------------------------------------------

    fun stateChanged() {
        if (enabled && !cameraUp && !locked) floater.show() else floater.hide()
        floater.paused = paused
        gen++
        handler.removeCallbacks(scanTask)
        queued = false
        listen(active)
        if (active) {
            moved = true
            queue(0, true)
        } else {
            overlay.animate().cancel()
            overlay.items = emptyList()
            shown = emptyList(); shownKey = ""; shownA11yKey = ""; shownWindow = -1
            // Zero retention: paused, off or locked means the translations in memory are wiped.
            if (!enabled || paused || locked) cache.clear()
        }
    }

    fun togglePause() { paused = !paused; stateChanged() }

    /** The camera screen hides the tab and stops screen translation while it's open. */
    fun setCameraUp(up: Boolean) {
        if (cameraUp == up) return
        cameraUp = up
        stateChanged()
    }

    private fun openCamera() {
        startActivity(Intent(this, CameraActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }

    // ---- events --------------------------------------------------------------------------------

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (enabled) checkLock()
        if (!active || e.packageName == packageName) return
        val gap = MIN_SCAN_GAP_MS - (SystemClock.uptimeMillis() - lastScanEnd)
        val refresh = maxOf(CONTENT_SETTLE_MS, gap)
        when (e.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                // Hide only what sits inside the view that scrolled. A sliding banner or an
                // auto-scrolling list used to hide the whole screen every few seconds, which is
                // the English → Chinese → English flashing.
                val b = Rect()
                e.source?.getBoundsInScreen(b)
                val showing = overlay.items
                if (b.isEmpty || showing.isEmpty()) { moved(); return }
                val keep = showing.filter { !Rect.intersects(it.rect, b) }
                if (keep.size == showing.size) { queue(refresh, false); return }
                if (keep.isEmpty()) { moved(); return }
                gen++
                moved = true
                overlay.items = keep
                queue(MOVE_SETTLE_MS, true)
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> prune(refresh)
            else -> queue(refresh, false)
        }
    }

    private fun moved(why: String = "moved") {
        Log.d(TAG, "hide all: $why")
        moved = true
        hideNow()
        queue(MOVE_SETTLE_MS, true)
    }

    /**
     * Samsung sends window-state events for pop-ups, toasts, status bar changes and countdown
     * timers too. Instead of hiding everything (the flashing), drop only the labels whose text
     * is gone or has moved. Only a different app, or most of the text changing, hides it all.
     */
    private fun prune(refresh: Long) {
        val showing = overlay.items
        if (showing.isEmpty()) { queue(refresh, false); return }
        val snap = collect()
        if (snap.shotWindow != shownWindow) { moved("window changed"); return }
        val now = snap.items.mapTo(HashSet()) { itemKey(it) }
        val fixed = showing.count { !it.ocr }
        val keep = showing.filter { it.ocr || itemKey(it) in now }
        val lost = showing.size - keep.size
        when {
            lost == 0 -> queue(refresh, false)
            fixed > 0 && lost * 2 > fixed -> moved("most text changed")
            else -> { overlay.items = keep; queue(refresh, false) }
        }
    }

    /** A finger went down somewhere on screen: hide straight away, like Lens. */
    private fun touched() {
        if (!active) return
        hideNow()
        queue(MOVE_SETTLE_MS + 90, true)
    }

    private fun hideNow() {
        gen++
        overlay.animate().cancel()
        overlay.alpha = 1f
        if (overlay.items.isNotEmpty()) overlay.items = emptyList()
    }

    private fun queue(delay: Long, restart: Boolean) {
        if (queued && !restart) return
        handler.removeCallbacks(scanTask)
        queued = true
        handler.postDelayed(scanTask, delay)
    }

    // ---- one scan: collect -> screenshot -> OCR -> colours -> translate -> draw ----------------

    private class Snap(val items: List<Item>, val shotWindow: Int, val shotCover: Region)

    private fun scan() {
        checkLock()
        if (!active) return
        if (scanning) { rescan = true; return }
        val myGen = gen
        val snap = collect()
        val a11yKey = keyOf(snap.items)

        // Tapped without anything moving: put the last translation straight back.
        if (overlay.items.isEmpty() && shown.isNotEmpty() && !moved &&
            a11yKey.isNotEmpty() && a11yKey == shownA11yKey) overlay.items = shown

        scanning = true
        shoot(myGen, snap.shotWindow) { bmp, wb ->
            if (myGen != gen || !active) { bmp?.recycle(); finish(); return@shoot }
            ocr(bmp) { lines ->
                val all = ArrayList(snap.items)
                if (wb != null) for ((r0, text) in lines) {
                    val r = Rect(r0).apply { offset(wb.left, wb.top) }
                    if (snap.shotCover.contains(r.centerX(), r.centerY())) continue
                    if (snap.items.any { it.rect.contains(r.centerX(), r.centerY()) }) continue
                    all.add(Item(r, text, snap.shotWindow, ocr = true))
                }
                for (it in all) colorize(it, if (it.window == snap.shotWindow) bmp else null, wb)
                bmp?.recycle()
                translateAll(all.map { it.zh }) {
                    finish()
                    if (myGen == gen && active) commit(all, a11yKey, snap.shotWindow)
                }
            }
        }
    }

    private fun finish() {
        scanning = false
        lastScanEnd = SystemClock.uptimeMillis()
        if (rescan) { rescan = false; queue(MOVE_SETTLE_MS, false) }
    }

    private fun commit(all: List<Item>, a11yKey: String, window: Int) {
        val fresh = Label.dedupe(all.filter { i -> cache.get(i.zh)?.also { i.en = it } != null })
        val list = steady(fresh, if (window == shownWindow && !moved) overlay.items else emptyList())
        moved = false
        shownA11yKey = a11yKey
        shownWindow = window
        val key = keyOf(list)
        if (key == shownKey && overlay.items.isNotEmpty()) return
        val fadeIn = overlay.items.isEmpty()
        shown = list
        shownKey = key
        overlay.items = list
        if (fadeIn && list.isNotEmpty()) {
            overlay.alpha = 0f
            overlay.animate().alpha(1f).setDuration(110).start()
        }
    }

    /**
     * Keeps the screen steady between scans. A label that is found again (same text, about the
     * same place) keeps its old position and colours, so nothing jiggles or re-fades. The picture
     * reader sometimes misses a line for one scan; that label stays up for one more scan instead
     * of blinking off and on.
     */
    private fun steady(fresh: List<Item>, prev: List<Item>): List<Item> {
        if (prev.isEmpty()) return fresh
        val tol = (10 * resources.displayMetrics.density).toInt()
        fun near(a: Rect, b: Rect) = a.left in b.left - tol..b.left + tol &&
            a.top in b.top - tol..b.top + tol &&
            a.right in b.right - tol..b.right + tol && a.bottom in b.bottom - tol..b.bottom + tol
        val used = HashSet<Item>()
        val out = ArrayList<Item>(fresh.size)
        for (n in fresh) {
            val p = prev.firstOrNull { it !in used && it.zh == n.zh && near(it.rect, n.rect) }
            if (p != null) { used.add(p); p.misses = 0; p.en = n.en; out.add(p) } else out.add(n)
        }
        for (p in prev) if (p !in used && p.ocr && p.misses < 1 &&
            out.none { Rect.intersects(it.rect, p.rect) }) { p.misses++; out.add(p) }
        return out
    }

    private fun itemKey(it: Item) =
        "${it.rect.left / 8},${it.rect.top / 8},${it.rect.width() / 8},${it.rect.height() / 8}:${it.zh}"

    private fun keyOf(items: List<Item>) = items.joinToString("|") { itemKey(it) }

    /** Every visible window, top-most first. Text hidden under a higher window is skipped. */
    private fun collect(): Snap {
        val found = ArrayList<Item>()
        val covered = Region()
        var shotWindow = -1
        var shotCover = Region()
        for (w in windows) {
            if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
            val root = w.root ?: continue
            val wr = Region().also { w.getRegionInScreen(it) }
            if (root.packageName != packageName) {
                if (shotWindow == -1 && w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                    shotWindow = w.id
                    shotCover = Region(covered)
                }
                val mine = ArrayList<Item>()
                collectNode(root, mine, w.id, 0)
                mine.filterTo(found) { !covered.contains(it.rect.centerX(), it.rect.centerY()) }
            }
            covered.op(wr, Region.Op.UNION)
        }
        return Snap(found, shotWindow, shotCover)
    }

    private fun collectNode(n: AccessibilityNodeInfo, out: MutableList<Item>, window: Int, depth: Int) {
        if (out.size >= MAX_ITEMS || depth > 60) return
        val text = n.text?.toString()
            ?: if (n.childCount == 0) n.contentDescription?.toString() else null
        if (text != null && n.isVisibleToUser && CJK.containsMatchIn(text)) {
            val r = Rect()
            n.getBoundsInScreen(r)
            if (r.width() > 0 && r.height() > 0) out.add(Item(r, text.trim(), window))
        }
        for (i in 0 until n.childCount) n.getChild(i)?.let { collectNode(it, out, window, depth + 1) }
    }

    /** Screenshot just the app's window (never our own layers). */
    private fun shoot(myGen: Int, windowId: Int, done: (Bitmap?, Rect?) -> Unit) {
        if (windowId == -1) { done(null, null); return }
        val wait = SHOT_GAP_MS - (SystemClock.uptimeMillis() - lastShot)
        if (wait > 0) {
            handler.postDelayed({
                if (myGen != gen) done(null, null) else shoot(myGen, windowId, done)
            }, wait)
            return
        }
        val win = windows.firstOrNull { it.id == windowId }
        if (win == null) { done(null, null); return }
        val wb = Rect().also { win.getBoundsInScreen(it) }
        lastShot = SystemClock.uptimeMillis()
        takeScreenshotOfWindow(windowId, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(res: ScreenshotResult) {
                val hb = res.hardwareBuffer
                val bmp = runCatching {
                    Bitmap.wrapHardwareBuffer(hb, res.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                }.getOrNull()
                hb.close()
                done(bmp, if (bmp != null) wb else null)
            }
            override fun onFailure(code: Int) = done(null, null)   // e.g. banking apps block it
        })
    }

    private fun ocr(bmp: Bitmap?, done: (List<Pair<Rect, String>>) -> Unit) {
        if (bmp == null) { done(emptyList()); return }
        recognizer.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { t ->
                done(t.textBlocks.flatMap { it.lines }.mapNotNull { l ->
                    val b = l.boundingBox ?: return@mapNotNull null
                    if (CJK.containsMatchIn(l.text)) b to l.text else null
                })
            }
            .addOnFailureListener { done(emptyList()) }
    }

    private fun colorize(it: Item, bmp: Bitmap?, wb: Rect?) {
        val c = if (bmp != null && wb != null)
            Colors.sample(bmp, Rect(it.rect).apply { offset(-wb.left, -wb.top) }) else null
        if (c != null) { it.bg = c.first; it.fg = c.second; return }
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        it.bg = if (night) 0xFF2A2A2E.toInt() else 0xFFF4F4F6.toInt()
        it.fg = if (night) Color.WHITE else 0xFF111111.toInt()
    }

    /** Translate everything missing from the cache; call [done] when all are back (or after a cap). */
    private fun translateAll(texts: List<String>, done: () -> Unit) {
        val missing = texts.filter { cache.get(it) == null }.distinct()
        if (missing.isEmpty()) { done(); return }
        var left = missing.size
        var fired = false
        val timeout = Runnable { if (!fired) { fired = true; done() } }
        handler.postDelayed(timeout, TRANSLATE_WAIT_MS)
        for (zh in missing) {
            val task = inFlight.getOrPut(zh) {
                translator.translate(zh).addOnCompleteListener { t ->
                    inFlight.remove(zh)
                    if (t.isSuccessful) cache.put(zh, t.result)
                }
            }
            task.addOnCompleteListener {
                left--
                if (left == 0) {
                    handler.removeCallbacks(timeout)
                    if (!fired) { fired = true; done() } else queue(0, false)   // late: redraw
                }
            }
        }
    }

    /** Rotating: the tab goes back to its edge, and the old English is cleared. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::floater.isInitialized) return
        floater.reposition()
        if (active) moved("rotated")
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        enabled = false
        if (::floater.isInitialized) floater.hide()
        runCatching { unregisterReceiver(lockWatcher) }
        runCatching { getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayWatcher) }
        runCatching { wm.removeView(overlay) }
        runCatching { translator.close() }
        runCatching { recognizer.close() }
        super.onDestroy()
    }
}
