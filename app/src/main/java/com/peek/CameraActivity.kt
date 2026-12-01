package com.peek

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.Executors

/** Point the camera (or pick a photo) and get English painted over the Chinese, like Lens. */
class CameraActivity : ComponentActivity() {

    private lateinit var preview: PreviewView
    private lateinit var photo: PhotoView
    private lateinit var status: TextView
    private lateinit var shutter: View
    private lateinit var retake: TextView
    private lateinit var original: TextView
    private var capture: ImageCapture? = null
    private var provider: ProcessCameraProvider? = null
    private lateinit var translator: Translator
    private lateinit var recognizer: TextRecognizer
    private lateinit var cache: Cache
    private val io = Executors.newSingleThreadExecutor()
    private var job = 0
    private var showingResult = false

    private val pick = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) load(uri)
    }
    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startCamera() else say("Camera is off for Peek. You can still pick a photo from the gallery.")
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        translator = TranslateService.newTranslator()
        recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        cache = Cache.of(this)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        photo = PhotoView(this).apply { visibility = View.GONE }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        root.addView(photo, FrameLayout.LayoutParams(-1, -1))

        val controls = FrameLayout(this).apply { fitsSystemWindows = true }
        root.addView(controls, FrameLayout.LayoutParams(-1, -1))

        controls.addView(roundIcon("✕") { onBack() },
            FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.START).apply {
                leftMargin = dp(16); topMargin = dp(12)
            })

        status = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply { setColor(0x99000000.toInt()); cornerRadius = dp(18).toFloat() }
        }
        controls.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            .apply { topMargin = dp(18); leftMargin = dp(72); rightMargin = dp(72) })

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(28), dp(24), dp(28), dp(28))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0xAA000000.toInt(), 0x00000000))
        }
        bar.addView(GalleryButton(this).apply { setOnClickListener { openGallery() } },
            LinearLayout.LayoutParams(dp(54), dp(54)))
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val center = FrameLayout(this)
        shutter = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
                setStroke(dp(5), 0x66FFFFFF)
            }
            contentDescription = "Take photo"
            setOnClickListener { takePhoto() }
        }
        retake = pill("Retake") { backToCamera() }.apply { visibility = View.GONE }
        center.addView(shutter, FrameLayout.LayoutParams(dp(76), dp(76), Gravity.CENTER))
        center.addView(retake, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        bar.addView(center, LinearLayout.LayoutParams(dp(110), dp(80)))

        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        original = pill("Original") {}.apply {
            visibility = View.INVISIBLE
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { photo.showOriginal = true; v.alpha = 0.6f }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { photo.showOriginal = false; v.alpha = 1f }
                }
                true
            }
        }
        bar.addView(original, LinearLayout.LayoutParams(-2, -2))
        controls.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        setContentView(root)
        onBackPressedDispatcher.addCallback(this) { onBack() }

        say("Point at Chinese and tap the button")
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else askCamera.launch(Manifest.permission.CAMERA)
    }

    override fun onResume() { super.onResume(); TranslateService.instance?.setCameraUp(true) }
    override fun onPause() { TranslateService.instance?.setCameraUp(false); super.onPause() }

    override fun onDestroy() {
        runCatching { translator.close() }
        runCatching { recognizer.close() }
        io.shutdown()
        super.onDestroy()
    }

    private fun onBack() { if (showingResult) backToCamera() else finish() }

    private fun say(text: String) {
        status.text = text
        status.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    // ---- camera ---------------------------------------------------------------------------------

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get().also { this.provider = it }
            if (showingResult) return@addListener     // a photo is already up; keep the camera off
            val pv = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
            val cap = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, pv, cap)
                capture = cap
            }.onFailure { say("Couldn't open the camera. You can still pick a photo.") }
        }, mainExecutor)
    }

    /** Turns the camera (and its green privacy dot) off while a photo is on screen. */
    private fun stopCamera() {
        runCatching { provider?.unbindAll() }
        capture = null
    }

    private fun takePhoto() {
        val cap = capture ?: return
        shutter.isEnabled = false
        say("Reading…")
        cap.takePicture(mainExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val rot = image.imageInfo.rotationDegrees
                val raw = image.toBitmap()
                image.close()
                shutter.isEnabled = true
                val m = Matrix().apply {
                    val k = 2400f / maxOf(raw.width, raw.height)
                    if (k < 1f) postScale(k, k)
                    postRotate(rot.toFloat())
                }
                show(Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true))
            }
            override fun onError(e: ImageCaptureException) {
                shutter.isEnabled = true
                say("Couldn't take the photo. Try again.")
            }
        })
    }

    private fun openGallery() = pick.launch(
        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    private fun load(uri: Uri) {
        say("Reading…")
        io.execute {
            val bmp = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { dec, info, _ ->
                    dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val s = info.size
                    val k = 2400f / maxOf(s.width, s.height)
                    if (k < 1f) dec.setTargetSize((s.width * k).toInt(), (s.height * k).toInt())
                }
            }.getOrNull()
            runOnUiThread { if (bmp != null) show(bmp) else say("Couldn't open that picture.") }
        }
    }

    // ---- result ---------------------------------------------------------------------------------

    private fun setResultMode(on: Boolean) {
        showingResult = on
        photo.visibility = if (on) View.VISIBLE else View.GONE
        shutter.visibility = if (on) View.GONE else View.VISIBLE
        retake.visibility = if (on) View.VISIBLE else View.GONE
        original.visibility = if (on) View.VISIBLE else View.INVISIBLE
    }

    private fun backToCamera() {
        job++
        setResultMode(false)
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        photo.bitmap = null
        photo.items = emptyList()
        say("Point at Chinese and tap the button")
    }

    private fun show(bmp: Bitmap) {
        val my = ++job
        photo.items = emptyList()
        photo.bitmap = bmp
        setResultMode(true)
        stopCamera()
        say("Translating…")
        recognizer.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { t ->
                if (my != job) return@addOnSuccessListener
                val items = t.textBlocks.flatMap { it.lines }.mapNotNull { l ->
                    val r = l.boundingBox ?: return@mapNotNull null
                    if (!CJK.containsMatchIn(l.text)) return@mapNotNull null
                    Item(Rect(r), l.text, ocr = true).also { item ->
                        Colors.sample(bmp, r)?.let { (bg, fg) -> item.bg = bg; item.fg = fg }
                    }
                }
                if (items.isEmpty()) { say("No Chinese found in this picture."); return@addOnSuccessListener }
                translate(items) {
                    if (my != job) return@translate
                    if (items.all { it.en == null }) {
                        say("Google language pack missing. Open Peek → Settings to download it.")
                        return@translate
                    }
                    photo.items = Label.dedupe(items.filter { it.en != null })
                    photo.alpha = 1f
                    say("")
                }
            }
            .addOnFailureListener { if (my == job) say("Couldn't read this picture.") }
    }

    private fun translate(items: List<Item>, done: () -> Unit) {
        var left = items.size
        for (it in items) {
            val hit = cache.get(it.zh)
            if (hit != null) { it.en = hit; if (--left == 0) done(); continue }
            translator.translate(it.zh)
                .addOnSuccessListener { en -> it.en = en; cache.put(it.zh, en) }
                .addOnCompleteListener { if (--left == 0) done() }
        }
    }

    // ---- small widgets --------------------------------------------------------------------------

    private fun roundIcon(glyph: String, onClick: () -> Unit) = TextView(this).apply {
        text = glyph
        textSize = 18f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x66000000) }
        setOnClickListener { onClick() }
    }

    private fun pill(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 15f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(18), dp(12), dp(18), dp(12))
        background = GradientDrawable().apply { setColor(0x55FFFFFF); cornerRadius = dp(24).toFloat() }
        setOnClickListener { onClick() }
    }
}

/** Shows a photo fitted to the screen with English painted over each Chinese line. */
class PhotoView(ctx: Context) : View(ctx) {
    var bitmap: Bitmap? = null
        set(v) { field = v; invalidate() }
    var items: List<Item> = emptyList()
        set(v) { field = v; invalidate() }
    var showOriginal = false
        set(v) { field = v; invalidate() }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val d = resources.displayMetrics.density

    override fun onDraw(c: Canvas) {
        val b = bitmap ?: return
        val s = minOf(width / b.width.toFloat(), height / b.height.toFloat())
        val ox = (width - b.width * s) / 2
        val oy = (height - b.height * s) / 2
        c.save(); c.translate(ox, oy); c.scale(s, s); c.drawBitmap(b, 0f, 0f, paint); c.restore()
        if (showOriginal) return
        val boxes = items.map { val r = it.rect
            RectF(ox + r.left * s, oy + r.top * s, ox + r.right * s, oy + r.bottom * s) }
        Label.drawAll(c, items, boxes, RectF(ox, oy, ox + b.width * s, oy + b.height * s), d)
    }
}

/** Round button with a little picture icon. */
class GalleryButton(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.style = Paint.Style.FILL
        p.color = 0x55FFFFFF
        c.drawCircle(w / 2, h / 2, minOf(w, h) / 2, p)
        val s = minOf(w, h) * 0.22f
        val cx = w / 2; val cy = h / 2
        p.color = Color.WHITE
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.8f * d
        c.drawRoundRect(cx - s, cy - s * 0.8f, cx + s, cy + s * 0.8f, s * 0.25f, s * 0.25f, p)
        p.style = Paint.Style.FILL
        c.drawCircle(cx + s * 0.45f, cy - s * 0.3f, s * 0.16f, p)
        c.drawPath(Path().apply {
            moveTo(cx - s * 0.8f, cy + s * 0.6f); lineTo(cx - s * 0.25f, cy - s * 0.05f)
            lineTo(cx + s * 0.15f, cy + s * 0.35f); lineTo(cx + s * 0.4f, cy + s * 0.15f)
            lineTo(cx + s * 0.8f, cy + s * 0.6f); close()
        }, p)
    }
}
