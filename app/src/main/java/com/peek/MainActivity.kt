package com.peek

import android.app.Activity
import android.app.AppOpsManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel

/**
 * Screens: Intro (first launch, or "How Peek works"), Setup (forced until every step is done),
 * Home (start/stop, camera) and Settings (gear on Home).
 */
class MainActivity : Activity() {

    private enum class Screen { INTRO, SETUP, HOME, SETTINGS }

    private companion object {
        const val REPO = "https://github.com/fawzanalim/peek"
    }

    private class Step(
        val title: String, val done: Boolean, val doneText: String, val why: String,
        val howTo: List<String>, val actions: List<Pair<String, () -> Unit>>,
        val skip: Pair<String, () -> Unit>? = null, val note: String? = null,
        val current: Int = -1, val hint: (() -> View)? = null,
    )

    /** Where Samsung's "restricted settings" lock stands for Peek (apps not from the Play Store). */
    private enum class Gate { LOCKED, UNLOCKABLE, OPEN, UNKNOWN }

    private val brand = 0xFF1A73E8.toInt()
    private val green = 0xFF1E8E3E.toInt()
    private var dark = false
    private val bgColor get() = if (dark) 0xFF121316.toInt() else 0xFFF3F5F9.toInt()
    private val cardColor get() = if (dark) 0xFF1E2025.toInt() else 0xFFFFFFFF.toInt()
    private val textColor get() = if (dark) 0xFFECEEF2.toInt() else 0xFF1B1D21.toInt()
    private val subColor get() = if (dark) 0xFF9AA0AA.toInt() else 0xFF5F6672.toInt()
    private val tonal get() = if (dark) 0xFF26303F.toInt() else 0xFFE4EEFD.toInt()
    private val line get() = if (dark) 0xFF2C2F36.toInt() else 0xFFE6E9EF.toInt()

    private val prefs by lazy { getSharedPreferences("p", MODE_PRIVATE) }
    private var screen: Screen? = null
    private var introFromSettings = false
    private var introPage = 0
    private var downloading = false
    private var downloadFailed = false

    private lateinit var introTitle: TextView
    private lateinit var introBody: TextView
    private lateinit var introText: LinearLayout
    private lateinit var introDots: LinearLayout
    private lateinit var introNext: TextView
    private lateinit var progress: LinearLayout
    private lateinit var stepsBox: LinearLayout
    private lateinit var startBtn: TextView
    private lateinit var statusText: TextView

    private val name get() = getString(R.string.app_name)

    // ---- lifecycle -------------------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        window.statusBarColor = bgColor
        window.navigationBarColor = bgColor
        if (!dark) window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    override fun onResume() {
        super.onResume()
        RemoteModelManager.getInstance()
            .isModelDownloaded(TranslateRemoteModel.Builder(TranslateLanguage.CHINESE).build())
            .addOnSuccessListener { ready ->
                if (ready != packReady()) { prefs.edit().putBoolean("pack", ready).apply(); route() }
            }
        route()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            screen == Screen.SETTINGS -> showHome()
            screen == Screen.INTRO && introFromSettings -> showSettings()
            else -> super.onBackPressed()
        }
    }

    private fun route() {
        val s = screen
        when {
            !prefs.getBoolean("intro", false) -> if (s != Screen.INTRO) showIntro(false)
            s == Screen.INTRO -> {}
            !allDone() && s != Screen.SETUP -> showSetup()
            s == null -> showHome()
            s == Screen.SETUP -> renderSetup()
            s == Screen.HOME -> renderHome()
            s == Screen.SETTINGS -> showSettings(animate = false)
        }
    }

    // ---- state -----------------------------------------------------------------------------------

    private fun packReady() = prefs.getBoolean("pack", false)

    private fun accessOn(): Boolean {
        val me = ComponentName(this, TranslateService::class.java)
        val list = Settings.Secure.getString(contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return list.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    /**
     * Read from the app-op Android uses for the lock: ERRORED = switch still greyed out,
     * IGNORED = you've tapped it once, so App info now offers "Allow restricted settings",
     * ALLOWED = unlocked (or never locked, e.g. installed over USB).
     */
    private fun gate(): Gate = runCatching {
        val ops = getSystemService(AppOpsManager::class.java)
        when (ops.unsafeCheckOpNoThrow("android:access_restricted_settings", applicationInfo.uid, packageName)) {
            AppOpsManager.MODE_ERRORED -> Gate.LOCKED
            AppOpsManager.MODE_IGNORED -> Gate.UNLOCKABLE
            else -> Gate.OPEN
        }
    }.getOrDefault(Gate.UNKNOWN)

    private var triedSwitch = false     // opened Peek's switch at least once this session

    private fun sideSkipped() = prefs.getBoolean("skipSide", false)

    private fun sideButtonOn(): Boolean = sideSkipped() ||
        runCatching { getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT) }
            .getOrDefault(false)

    private fun batterySkipped() = prefs.getBoolean("skipBattery", false)

    private fun batteryOn() = batterySkipped() || getSystemService(PowerManager::class.java)
        .isIgnoringBatteryOptimizations(packageName)

    private fun allDone() = packReady() && accessOn() && sideButtonOn() && batteryOn()

    // ---- building blocks -------------------------------------------------------------------------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Int) = v * resources.displayMetrics.density

    private fun round(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dpf(radius)
    }

    private fun ripple(color: Int, radius: Int, rippleColor: Int = 0x33FFFFFF) =
        RippleDrawable(ColorStateList.valueOf(rippleColor), round(color, radius), null)

    private fun tv(s: CharSequence, size: Float, color: Int, weight: Int = 0) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = when (weight) {
            2 -> Typeface.DEFAULT_BOLD
            1 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> Typeface.DEFAULT
        }
        setLineSpacing(0f, 1.15f)
    }

    private fun button(s: String, primary: Boolean = true, onClick: () -> Unit) =
        tv(s, 16f, if (primary) Color.WHITE else brand, 1).apply {
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(15), dp(20), dp(15))
            background = if (primary) ripple(brand, 16) else ripple(tonal, 16, 0x221A73E8)
            setOnClickListener { onClick() }
        }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = round(cardColor, 22)
        setPadding(dp(18), dp(16), dp(18), dp(16))
        if (!dark) elevation = dpf(1)
    }

    private fun logo(size: Int) = ImageView(this).apply {
        setImageResource(R.drawable.logo)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    private fun mw(top: Int = 0) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }

    private fun setScreen(s: Screen, root: View, scroll: Boolean = true, animate: Boolean = true) {
        screen = s
        val content: View = if (scroll) ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        } else root
        content.setBackgroundColor(bgColor)
        content.fitsSystemWindows = true
        setContentView(content)
        if (animate) {
            root.alpha = 0f
            root.translationY = dpf(14)
            root.animate().alpha(1f).translationY(0f).setDuration(280)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    // ---- intro -----------------------------------------------------------------------------------

    private val pages get() = listOf(
        "Chinese apps, in English" to
            "Hold the side button. English appears right on top of the Chinese, in the same colours: " +
            "in apps, in pictures and in notifications.",
        "Keep using your phone" to
            "Scroll and tap as usual. The English hides while you scroll and comes back when you stop. " +
            "The tab on the edge pauses it, opens the camera, or closes it.",
        "Stays on your phone" to
            "Translation runs on the phone, so it's instant and works without a VPN. " +
            "Only the one-time Google language pack (ML Kit) is downloaded. Peek pauses itself when the phone is locked.",
        "Your privacy" to
            "Peek reads the screen only to translate it, right on the phone. Nothing you see, type or " +
            "photograph is sent anywhere, and screenshots and photos are never saved. " +
            "Settings → Privacy explains it all.",
    )

    private fun showIntro(fromSettings: Boolean) {
        introFromSettings = fromSettings
        introPage = 0
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(24))
        }
        val top = FrameLayout(this)
        top.addView(tv(if (fromSettings) "Close" else "Skip", 15f, subColor, 1).apply {
            setPadding(dp(12), dp(12), dp(4), dp(12))
            setOnClickListener { finishIntro() }
        }, FrameLayout.LayoutParams(-2, -2, Gravity.END))
        root.addView(top, mw())

        root.addView(DemoView(this), LinearLayout.LayoutParams(-1, 0, 1f))

        introDots = LinearLayout(this).apply { gravity = Gravity.CENTER }
        repeat(pages.size) {
            introDots.addView(View(this), LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                leftMargin = dp(4); rightMargin = dp(4)
            })
        }
        root.addView(introDots, mw(20))

        introText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        introTitle = tv("", 26f, textColor, 2).apply { gravity = Gravity.CENTER }
        introBody = tv("", 15.5f, subColor).apply {
            gravity = Gravity.CENTER
            minLines = 4
            setPadding(dp(4), dp(10), dp(4), 0)
        }
        introText.addView(introTitle)
        introText.addView(introBody)
        root.addView(introText, mw(16))

        introNext = button("Next") {
            if (introPage < pages.size - 1) { introPage++; updateIntro(true) } else finishIntro()
        }
        root.addView(introNext, mw(16))

        setScreen(Screen.INTRO, root, scroll = false)
        updateIntro(false)
    }

    private fun updateIntro(animate: Boolean) {
        val (title, body) = pages[introPage]
        val apply = {
            introTitle.text = title
            introBody.text = body
        }
        if (animate) {
            introText.animate().alpha(0f).translationX(-dpf(16)).setDuration(120).withEndAction {
                apply()
                introText.translationX = dpf(16)
                introText.animate().alpha(1f).translationX(0f).setDuration(200).start()
            }.start()
        } else apply()
        for (i in 0 until introDots.childCount) {
            val dot = introDots.getChildAt(i)
            dot.background = GradientDrawable().apply {
                cornerRadius = dpf(4)
                setColor(if (i == introPage) brand else line)
            }
            dot.layoutParams = (dot.layoutParams as LinearLayout.LayoutParams).apply {
                width = if (i == introPage) dp(22) else dp(8)
            }
        }
        introDots.requestLayout()
        val last = introPage == pages.size - 1
        introNext.text = if (!last) "Next" else if (introFromSettings) "Done" else "Get started"
    }

    private fun finishIntro() {
        prefs.edit().putBoolean("intro", true).apply()
        if (introFromSettings) showSettings()
        else if (!allDone()) showSetup() else showHome()
    }

    // ---- setup -----------------------------------------------------------------------------------

    private fun steps(): List<Step> = listOf(
        Step("Google language pack", packReady(), "Downloaded · works offline",
            why = "$name translates with Google ML Kit, Google's toolkit that lets apps run machine " +
                "learning on the phone itself. Its Chinese → English pack is the same model the Google " +
                "Translate app uses in offline mode. About 30 MB: it downloads once from Google, then " +
                "translation runs on your phone with no internet. It's stored inside $name and is " +
                "deleted when you uninstall $name.",
            howTo = listOf(
                "Turn your VPN on. Google is blocked in China.",
                "Tap Download and wait about a minute. You can turn the VPN off afterwards."),
            actions = listOf((if (downloading) "Downloading…" else "Download") to { downloadPack() }),
            note = if (downloadFailed) "Download failed. Check the VPN is on, then try again." else null),
        screenAccessStep(),
        Step("Side button (optional)", sideButtonOn(),
            if (sideSkipped()) "Skipped · use the Start button" else "Hold the side button to start or stop",
            why = "Holding the side button will start and stop $name from any app. This replaces Gemini " +
                "on that button. Circle to Search on the home button isn't affected.",
            howTo = listOf(
                "Tap Open settings → Device assistance app → $name → OK.",
                "Check Settings → Advanced features → Side button → Press and hold is set to " +
                    "Digital assistant. It is by default."),
            actions = listOf("Open settings" to { openAssistant() }),
            hint = { HintView(this, HintView.Kind.ROW, "Device assistance app", dark) },
            skip = "Skip, I'll use the tab or the Start button" to {
                prefs.edit().putBoolean("skipSide", true).apply(); renderSetup()
            }),
        Step("Battery (optional)", batteryOn(), if (batterySkipped()) "Skipped" else "Unrestricted",
            why = "Most people can skip this. Android keeps screen access running on its own, and " +
                "$name uses no battery while it's paused. Only allow this if Samsung ever switches " +
                "$name off by itself.",
            howTo = listOf("Tap Open settings → Battery → Unrestricted."),
            actions = listOf("Open settings" to { askBattery() }),
            skip = "Skip" to {
                prefs.edit().putBoolean("skipBattery", true).apply(); renderSetup()
            }),
    )

    private fun screenAccessStep(): Step {
        val g = gate()
        if (g == Gate.LOCKED || g == Gate.UNLOCKABLE) prefs.edit().putBoolean("wasLocked", true).apply()
        val why = "Lets $name see the Chinese on screen and draw English on top. Android shows a " +
            "strong warning because this access could read anything on screen; $name uses it only to " +
            "translate, on the phone, and sends nothing anywhere."
        val three = listOf(
            "Open $name's switch. It's greyed out: tap it anyway, then OK.",
            "Open App info → ⋮ (top right) → Allow restricted settings, then confirm.",
            "Open $name's switch again → turn it on → Allow.")
        return when {
            g == Gate.LOCKED -> Step("Screen access", false, "On",
                why = "$why Samsung locks this switch for apps not from the Play Store. Three quick taps unlock it:",
                howTo = three, current = 0,
                actions = listOf("Open $name's switch" to { openPeekSwitch() }),
                hint = { HintView(this, HintView.Kind.SWITCH_GREY, name, dark) })
            g == Gate.UNLOCKABLE -> Step("Screen access", false, "On",
                why = "$why Nearly there: the lock can be lifted now.",
                howTo = three, current = 1,
                actions = listOf("Open App info" to { openAppInfo() }),
                hint = { HintView(this, HintView.Kind.MENU, name, dark) })
            g == Gate.OPEN -> Step("Screen access", accessOn(), "On",
                why = why,
                howTo = if (prefs.getBoolean("wasLocked", false)) three
                    else listOf("Open $name's switch → turn it on → Allow."),
                current = if (prefs.getBoolean("wasLocked", false)) 2 else 0,
                actions = listOf("Open $name's switch" to { openPeekSwitch() }) +
                    (if (triedSwitch) listOf("Open App info" to { openAppInfo() }) else emptyList()),
                note = if (triedSwitch) "Switch still greyed out? Tap it, tap OK, then use Open App info." else null,
                hint = { HintView(this, HintView.Kind.SWITCH_ON, name, dark) })
            else -> Step("Screen access", accessOn(), "On",
                why = "$why Samsung locks this switch for apps not from the Play Store, so it takes two trips:",
                howTo = three,
                actions = listOf("Open $name's switch" to { openPeekSwitch() }, "Open App info" to { openAppInfo() }))
        }
    }

    private fun showSetup() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(32))
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(logo(46))
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        col.addView(tv("Set up $name", 24f, textColor, 2))
        col.addView(tv("For Galaxy S26 Ultra · about 3 minutes", 14f, subColor))
        head.addView(col)
        root.addView(head)

        progress = LinearLayout(this)
        repeat(4) {
            progress.addView(View(this), LinearLayout.LayoutParams(0, dp(5), 1f).apply {
                leftMargin = dp(2); rightMargin = dp(2)
            })
        }
        root.addView(progress, mw(20))

        stepsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(stepsBox, mw(8))
        setScreen(Screen.SETUP, root)
        renderSetup()
    }

    private fun renderSetup() {
        if (screen != Screen.SETUP) return
        val steps = steps()
        val current = steps.indexOfFirst { !it.done }
        for (i in 0 until progress.childCount) {
            progress.getChildAt(i).background = round(when {
                steps[i].done -> green
                i == current -> brand
                else -> line
            }, 3)
        }
        stepsBox.removeAllViews()
        steps.forEachIndexed { i, st ->
            stepsBox.addView(stepCard(i, st, i == current, current != -1 && i > current), mw(12))
        }
        if (current == -1) stepsBox.addView(allSetCard(), mw(16))
    }

    private fun badge(i: Int, done: Boolean, future: Boolean) = tv(if (done) "✓" else "${i + 1}", 15f,
        if (done) Color.WHITE else if (future) subColor else brand, 2).apply {
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (done) green else if (future) line else tonal)
        }
    }

    private fun stepCard(i: Int, st: Step, expanded: Boolean, future: Boolean): View {
        val c = card()
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(badge(i, st.done, future), LinearLayout.LayoutParams(dp(32), dp(32)))
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        col.addView(tv(st.title, 17f, if (future) subColor else textColor, 2))
        if (st.done) col.addView(tv(st.doneText, 13.5f, subColor))
        head.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(head)
        if (!expanded) return c

        c.addView(tv(st.why, 14.5f, subColor).apply { setPadding(0, dp(12), 0, dp(4)) })
        st.howTo.forEachIndexed { n, s ->
            val row = LinearLayout(this).apply { setPadding(0, dp(8), 0, 0) }
            val doneLine = st.current > n
            val now = st.current == n
            row.addView(tv(when {
                doneLine -> "✓"
                st.howTo.size > 1 -> "${n + 1}."
                else -> "•"
            }, 14.5f, if (doneLine) green else brand, 2), LinearLayout.LayoutParams(dp(22), -2))
            row.addView(tv(s, 14.5f, if (doneLine) subColor else textColor, if (now) 1 else 0).apply {
                if (doneLine) paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
            }, LinearLayout.LayoutParams(0, -2, 1f))
            c.addView(row)
        }
        st.hint?.let { c.addView(it(), mw(12)) }
        st.note?.let { c.addView(tv(it, 14f, 0xFFD93025.toInt(), 1).apply { setPadding(0, dp(10), 0, 0) }) }
        st.actions.forEachIndexed { n, (label, act) ->
            c.addView(button(label, primary = n == 0) { act() }, mw(if (n == 0) 16 else 8))
        }
        st.skip?.let { (label, act) ->
            c.addView(tv(label, 14f, subColor, 1).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(14), 0, dp(2))
                setOnClickListener { act() }
            }, mw())
        }
        return c
    }

    private fun allSetCard(): View {
        val c = card().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(20), dp(24), dp(20), dp(20)) }
        val tick = tv("✓", 30f, Color.WHITE, 2).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(green) }
            scaleX = 0f; scaleY = 0f
            animate().scaleX(1f).scaleY(1f).setStartDelay(150).setDuration(420)
                .setInterpolator(OvershootInterpolator(2.2f)).start()
        }
        c.addView(tick, LinearLayout.LayoutParams(dp(64), dp(64)))
        c.addView(tv("All set", 22f, textColor, 2).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) })
        c.addView(tv(if (sideSkipped()) "Open $name and tap Start whenever you need it."
            else "Hold the side button in any app to start. Hold it again, or tap ✕ on the edge tab, to stop.",
            14.5f, subColor).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
        c.addView(button("Start using $name") { showHome() }, mw(18))
        return c
    }

    // ---- home ------------------------------------------------------------------------------------

    private fun showHome() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(6), dp(22), dp(28))
        }
        val top = FrameLayout(this)
        top.addView(tv("⚙︎", 26f, subColor).apply {
            setPadding(dp(14), dp(10), dp(6), dp(10))
            contentDescription = "Settings"
            setOnClickListener { showSettings() }
        }, FrameLayout.LayoutParams(-2, -2, Gravity.END))
        root.addView(top, mw())

        root.addView(logo(92).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(16)
        })
        root.addView(tv(name, 34f, textColor, 2).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) })
        root.addView(tv("Chinese → English, right on your screen", 15f, subColor).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(2), 0, dp(28))
        })

        startBtn = tv("", 19f, Color.WHITE, 1).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(18))
            setOnClickListener { onStartStop() }
        }
        root.addView(startBtn, mw())
        statusText = tv("", 14f, subColor).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }
        root.addView(statusText)

        root.addView(button("Translate a photo", primary = false) {
            startActivity(Intent(this, CameraActivity::class.java))
        }, mw(14))

        val tips = card()
        tips.addView(tv("While it's on", 15f, textColor, 2))
        val tabRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(12), 0, 0) }
        tabRow.addView(object : View(this) {
            override fun onDraw(c: Canvas) = BubbleView.draw(c,
                RectF(0f, 0f, width.toFloat(), height.toFloat()), false, -1, resources.displayMetrics.density * 0.8f)
        }, LinearLayout.LayoutParams(dp(28), dp(100)))
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        for (s in listOf("Pause: stops translating, uses no battery", "Camera: translate a photo or picture",
            "Close: turns $name off")) {
            labels.addView(tv(s, 14f, subColor), LinearLayout.LayoutParams(-1, dp(33)).apply { })
            (labels.getChildAt(labels.childCount - 1) as TextView).gravity = Gravity.CENTER_VERTICAL
        }
        tabRow.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        tips.addView(tabRow)
        tips.addView(tv("The tab sits on the right edge. Drag it up or down to move it. Leave it there paused " +
            "and tap it when you need English. Locking the phone pauses $name.", 13.5f, subColor).apply { setPadding(0, dp(12), 0, 0) })
        root.addView(tips, mw(28))

        setScreen(Screen.HOME, root)
        renderHome()
    }

    private fun renderHome() {
        val on = TranslateService.instance != null && TranslateService.enabled
        startBtn.text = if (on) "Stop translating" else "Start translating"
        startBtn.background = ripple(if (on) 0xFFD93025.toInt() else brand, 18)
        statusText.text = when {
            on && TranslateService.paused -> "Paused · tap ▶ on the tab to translate"
            on -> "On. Switch to any app."
            sideSkipped() -> "Off"
            else -> "Off · or hold the side button in any app"
        }
    }

    private fun onStartStop() {
        val turnOn = !TranslateService.enabled
        if (!TranslateService.setOn(turnOn)) {
            Toast.makeText(this, "Screen access isn't running. Check Setup.", Toast.LENGTH_LONG).show()
            showSetup()
            return
        }
        if (turnOn) moveTaskToBack(true) else renderHome()
    }

    // ---- settings --------------------------------------------------------------------------------

    private fun showSettings(animate: Boolean = true) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(32))
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(tv("←", 24f, textColor).apply {
            setPadding(dp(4), dp(10), dp(16), dp(10))
            setOnClickListener { showHome() }
        })
        head.addView(tv("Settings", 24f, textColor, 2))
        root.addView(head)

        root.addView(section("Language pack"), mw(16))
        root.addView(packCard(), mw(8))

        root.addView(section("Privacy"), mw(24))
        root.addView(privacyCard(), mw(8))

        root.addView(section("Setup"), mw(24))
        val setup = card().apply { setPadding(dp(6), dp(6), dp(6), dp(6)) }
        steps().forEachIndexed { i, st ->
            if (i > 0) setup.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, 1))
            setup.addView(settingsRow(st.title, if (st.done) st.doneText else "Needs attention", st.done) {
                st.actions.first().second()
            })
        }
        root.addView(setup, mw(8))

        root.addView(section("Help"), mw(24))
        val help = card().apply { setPadding(dp(6), dp(6), dp(6), dp(6)) }
        help.addView(settingsRow("How $name works", "Watch the short intro again", null) { showIntro(true) })
        help.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, 1))
        help.addView(settingsRow("Source code", "github.com/fawzanalim/peek · open source, MIT", null) {
            openLink(REPO)
        })
        help.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, 1))
        help.addView(settingsRow("Report a problem", "Open an issue on GitHub", null) { openLink("$REPO/issues") })
        help.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, 1))
        help.addView(settingsRow("Updates", "Download the latest version from GitHub", null) {
            openLink("$REPO/releases/latest")
        })
        root.addView(help, mw(8))

        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: ""
        root.addView(tv("$name $version · Built for Galaxy S26 Ultra", 13f, subColor).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(28), 0, 0)
        }, mw())
        setScreen(Screen.SETTINGS, root, animate = animate)
    }

    /** What the translation pack is, where it comes from, and a way to remove it. */
    private fun packCard(): View {
        val c = card()
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv("Google ML Kit · Chinese → English", 16f, textColor, 2))
        col.addView(tv(if (packReady()) "Downloaded · about 30 MB · works offline" else "Not downloaded",
            13.5f, if (packReady()) green else 0xFFD93025.toInt(), 1))
        head.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(head)

        fun para(title: String, body: String) {
            c.addView(tv(title, 14.5f, textColor, 1).apply { setPadding(0, dp(14), 0, 0) })
            c.addView(tv(body, 14f, subColor).apply { setPadding(0, dp(3), 0, 0) })
        }
        para("What it is", "ML Kit is Google's free toolkit for running machine learning inside apps, " +
            "on the phone itself. This pack is its Chinese → English translation model, the same one the " +
            "Google Translate app uses when it works offline.")
        para("Where it comes from", "Downloaded once from Google's servers. Google is blocked in China, " +
            "so the download needs a VPN; nothing else in $name does.")
        para("Reading Chinese in pictures", "Also Google ML Kit: its Chinese text recognition. That part " +
            "ships inside $name, so there's nothing extra to download.")
        para("Storage", "Kept inside $name's private storage. Uninstalling $name deletes it, along with " +
            "everything else $name has saved.")

        if (packReady()) c.addView(button("Delete language pack", primary = false) { confirmDeletePack() }, mw(16))
        else c.addView(button("Download") { showSetup() }, mw(16))
        return c
    }

    /** Plain account of what Peek sees, keeps and sends. */
    private fun privacyCard(): View {
        val c = card()
        c.addView(tv("Everything happens on your phone", 16f, textColor, 2))
        fun item(title: String, body: String) {
            c.addView(tv(title, 14.5f, textColor, 1).apply { setPadding(0, dp(14), 0, 0) })
            c.addView(tv(body, 14f, subColor).apply { setPadding(0, dp(3), 0, 0) })
        }
        item("What $name looks at", "While it's on: the text apps show on screen, plus a screenshot of " +
            "the app you're in so it can read Chinese inside pictures. In the camera: the photo you take " +
            "or pick. It skips its own screens, pauses on the lock screen, and can't see apps that block " +
            "screenshots, such as banking apps.")
        item("What it keeps", "Screenshots and photos are used once, in memory, and thrown away; they're " +
            "never saved. Translations it has already made (the Chinese and its English) are kept inside " +
            "$name so repeats are instant. You can clear them below.")
        item("What it sends", "Nothing from your screen or photos ever leaves the phone. The only " +
            "internet use is downloading the Google language pack. Google's ML Kit may also report " +
            "anonymous usage stats, like how fast a translation ran, never your text or images.")
        item("Check for yourself", "$name is open source. Every line that touches your screen is " +
            "public at github.com/fawzanalim/peek.")
        item("Uninstalling", "Removes everything: the language pack, saved translations and settings. " +
            "$name doesn't use Android backup, so nothing comes back if you reinstall.")

        val n = Cache.of(this).size()
        c.addView(button(if (n > 0) "Clear saved translations ($n)" else "No saved translations",
            primary = false) {
            if (n > 0) android.app.AlertDialog.Builder(this)
                .setTitle("Clear saved translations?")
                .setMessage("$name forgets the $n translations it has saved. Text you see again is " +
                    "translated fresh, a little slower the first time.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear") { _, _ ->
                    Cache.of(this).clear()
                    showSettings(animate = false)
                }
                .show()
        }, mw(16))
        return c
    }

    private fun openLink(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(this, url, Toast.LENGTH_LONG).show() }
    }

    private fun confirmDeletePack() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Delete the language pack?")
            .setMessage("$name can't translate until it's downloaded again, which needs a VPN in China.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> deletePack() }
            .show()
    }

    private fun deletePack() {
        TranslateService.setOn(false)
        RemoteModelManager.getInstance()
            .deleteDownloadedModel(TranslateRemoteModel.Builder(TranslateLanguage.CHINESE).build())
            .addOnCompleteListener {
                prefs.edit().putBoolean("pack", false).apply()
                route()
            }
    }

    private fun section(s: String) = tv(s.uppercase(), 12f, subColor, 2).apply {
        letterSpacing = 0.1f
        setPadding(dp(6), 0, 0, 0)
    }

    private fun settingsRow(title: String, sub: String, done: Boolean?, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = ripple(Color.TRANSPARENT, 16, if (dark) 0x22FFFFFF else 0x14000000)
            setOnClickListener { onClick() }
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv(title, 16f, textColor, 1))
        col.addView(tv(sub, 13.5f, if (done == false) 0xFFD93025.toInt() else subColor))
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(tv(when (done) { true -> "✓"; false -> "!"; null -> "›" }, 18f,
            when (done) { true -> green; false -> 0xFFD93025.toInt(); null -> subColor }, 2))
        return row
    }

    // ---- step actions ----------------------------------------------------------------------------

    private fun downloadPack() {
        if (packReady() || downloading) return
        downloading = true
        downloadFailed = false
        renderSetup()
        TranslateService.newTranslator()
            .downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener {
                downloading = false
                prefs.edit().putBoolean("pack", true).apply()
                route()
            }
            .addOnFailureListener {
                downloading = false
                downloadFailed = true
                renderSetup()
            }
    }

    private fun openAccessibility() {
        val cn = ComponentName(this, TranslateService::class.java).flattenToString()
        fun highlight(i: Intent) = i
            .putExtra(":settings:fragment_args_key", cn)
            .putExtra(":settings:show_fragment_args",
                Bundle().apply { putString(":settings:fragment_args_key", cn) })
        // Samsung's "Installed apps" page first, then the normal Accessibility page.
        val ok = runCatching {
            startActivity(highlight(Intent("com.samsung.accessibility.installed_service")))
        }.isSuccess || runCatching {
            startActivity(highlight(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
        }.isSuccess
    }

    /** Straight to Peek's own switch where Android allows it; otherwise the Accessibility list. */
    private fun openPeekSwitch() {
        triedSwitch = true
        val cn = ComponentName(this, TranslateService::class.java).flattenToString()
        val ok = runCatching {
            startActivity(Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                .putExtra(Intent.EXTRA_COMPONENT_NAME, cn))
        }.isSuccess
        if (!ok) openAccessibility()
    }

    private fun openAppInfo() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun openAssistant() {
        runCatching { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
            .onFailure { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
    }

    private fun askBattery() {
        // Peek no longer asks for the "ignore battery optimisations" permission: it's one of the
        // things that gets sideloaded apps flagged. The app's own settings page does the same job.
        openAppInfo()
    }
}
