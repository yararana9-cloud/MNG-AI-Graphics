package com.mng.graphics

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

class MainActivity : Activity() {
    private enum class Mode { IMAGE, VIDEO, GAME, ASSISTANT }
    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)
    private var mode = Mode.IMAGE
    private var videoUri: Uri? = null
    private var source: Bitmap? = null
    private var result: Bitmap? = null
    private lateinit var content: LinearLayout
    private var originalView: ImageView? = null
    private var resultView: ImageView? = null
    private var statusView: TextView? = null
    private var progressView: ProgressBar? = null
    private var saveButton: Button? = null
    private var timeInput: EditText? = null

    companion object {
        private const val REQ_IMAGE = 101
        private const val REQ_VIDEO = 102
        private const val MAX_SIDE = 768
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(8, 11, 18)
        window.navigationBarColor = Color.rgb(8, 11, 18)
        val scroll = ScrollView(this).apply { setBackgroundColor(0xFF080B12.toInt()) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(28))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        scroll.addView(root)
        root.addView(textView("MNG  /  AI GRAPHICS", 23f, Color.WHITE, true))
        root.addView(textView("مختبر تحسين الصور والوسائط بالذكاء الاصطناعي", 14f, 0xFFB8C0D4.toInt()))
        root.addView(textView("معالجة محلية على الهاتف • Real-ESRGAN ×4", 11f, 0xFF8B93A7.toInt()))
        root.addView(space(16))
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        nav.addView(navButton("الصور") { showMode(Mode.IMAGE) }, weighted())
        nav.addView(navButton("الفيديو") { showMode(Mode.VIDEO) }, weighted())
        nav.addView(navButton("الألعاب") { showMode(Mode.GAME) }, weighted())
        nav.addView(navButton("المساعد") { showMode(Mode.ASSISTANT) }, weighted())
        root.addView(nav)
        root.addView(space(12))
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(content, LinearLayout.LayoutParams(-1, -2))
        root.addView(space(16))
        root.addView(textView("تنبيه: MNG تطبيق مستقل وليس DLSS 5 من NVIDIA. وضع الألعاب يحسّن لقطة شاشة مستوردة ولا يغيّر الرسم الحي أو FPS.", 11f, 0xFF9AA3B8.toInt()))
        setContentView(scroll)
        showMode(Mode.IMAGE)
    }

    private fun showMode(next: Mode) {
        mode = next
        source = null
        result = null
        videoUri = null
        content.removeAllViews()
        originalView = null
        resultView = null
        statusView = null
        progressView = null
        saveButton = null
        timeInput = null
        if (next == Mode.ASSISTANT) {
            buildAssistant()
            return
        }
        val card = panel()
        val title = when (next) {
            Mode.IMAGE -> "تحسين الصور ×4"
            Mode.VIDEO -> "مختبر إطارات الفيديو"
            Mode.GAME -> "تحسين لقطات الألعاب"
            else -> ""
        }
        val description = when (next) {
            Mode.IMAGE -> "اختر صورة من الهاتف. ينزّل التطبيق نموذج Real-ESRGAN أول مرة، ثم ينفّذ التحسين محلياً."
            Mode.VIDEO -> "استخرج إطاراً من الفيديو عند زمن تختاره، ثم حسّنه ×4 واحفظه كصورة."
            Mode.GAME -> "استورد لقطة من Genshin Impact أو Wuthering Waves وحسّن تفاصيلها. هذه ليست معالجة مباشرة داخل اللعبة."
            else -> ""
        }
        card.addView(textView(title, 19f, Color.WHITE, true))
        card.addView(space(6))
        card.addView(textView(description, 13f, 0xFFB8C0D4.toInt()))
        card.addView(space(12))
        when (next) {
            Mode.IMAGE -> card.addView(actionButton("اختيار صورة") { pick("image/*", REQ_IMAGE) })
            Mode.GAME -> card.addView(actionButton("اختيار لقطة شاشة") { pick("image/*", REQ_IMAGE) })
            Mode.VIDEO -> {
                timeInput = EditText(this).apply {
                    hint = "موضع الإطار بالثواني (مثال 2.0)"
                    setText("1.0")
                    setTextColor(Color.WHITE)
                    setHintTextColor(0xFF8B93A7.toInt())
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    background = rounded(0xFF151C2A.toInt(), 12)
                }
                card.addView(timeInput, LinearLayout.LayoutParams(-1, dp(50)))
                card.addView(space(8))
                card.addView(actionButton("اختيار فيديو") { pick("video/*", REQ_VIDEO) })
                card.addView(space(6))
                card.addView(secondaryButton("استخراج إطار الفيديو") { extractFrame() })
            }
            else -> Unit
        }
        card.addView(space(12))
        val previews = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(textView("الأصل", 12f, 0xFFB8C0D4.toInt()))
        right.addView(textView("بعد التحسين ×4", 12f, 0xFFB8C0D4.toInt()))
        originalView = preview()
        resultView = preview()
        left.addView(originalView)
        right.addView(resultView)
        previews.addView(left, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(5) })
        previews.addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(5) })
        card.addView(previews)
        card.addView(space(10))
        progressView = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        card.addView(progressView, LinearLayout.LayoutParams(-1, dp(7)))
        statusView = textView("اختر ملفاً للبدء.", 12f, 0xFFB8C0D4.toInt())
        card.addView(space(7))
        card.addView(statusView)
        card.addView(space(10))
        card.addView(actionButton("بدء تحسين الذكاء الاصطناعي ×4") { enhance() })
        card.addView(space(6))
        saveButton = secondaryButton("حفظ النتيجة") { saveResult() }.apply { isEnabled = false }
        card.addView(saveButton)
        content.addView(card)
    }

    private fun buildAssistant() {
        val card = panel()
        card.addView(textView("MNG Graphics Advisor", 19f, Color.WHITE, true))
        card.addView(space(6))
        card.addView(textView("مساعد إرشادي محلي متخصص بالرسوميات. يعمل دون اتصال، لكنه ليس نموذج محادثة توليدياً بمستوى ChatGPT.", 13f, 0xFFB8C0D4.toInt()))
        card.addView(space(12))
        val question = EditText(this).apply {
            hint = "اسأل عن تحسين الصور أو الفيديو أو الألعاب…"
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF8B93A7.toInt())
            minLines = 3
            gravity = Gravity.TOP or Gravity.RIGHT
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(0xFF151C2A.toInt(), 12)
        }
        card.addView(question, LinearLayout.LayoutParams(-1, dp(105)))
        card.addView(space(8))
        val answer = textView("ستظهر التوصية هنا.", 13f, 0xFFD7DCEC.toInt()).apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(0xFF151C2A.toInt(), 12)
        }
        card.addView(actionButton("تحليل السؤال") { answer.text = GraphicsAdvisor.answer(question.text.toString()) })
        card.addView(space(8))
        card.addView(answer)
        content.addView(card)
    }

    private fun pick(type: String, request: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            this.type = type
        }
        startActivityForResult(intent, request)
    }

    @Deprecated("Deprecated API retained for broad Android compatibility.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (requestCode == REQ_VIDEO) {
            videoUri = uri
            setStatus("تم اختيار الفيديو. استخرج الإطار عند الزمن المطلوب.")
        } else if (requestCode == REQ_IMAGE) {
            executor.execute {
                try {
                    val bitmap = decodeScaled(uri)
                    handler.post {
                        source = bitmap
                        result = null
                        originalView?.setImageBitmap(bitmap)
                        resultView?.setImageDrawable(null)
                        saveButton?.isEnabled = false
                        setStatus("تم تحميل الصورة: ${bitmap.width} × ${bitmap.height}")
                    }
                } catch (e: Exception) {
                    handler.post { setStatus("تعذر فتح الصورة: ${e.message}") }
                }
            }
        }
    }

    private fun decodeScaled(uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri).use { input ->
            if (input == null) throw IOException("تعذر فتح الصورة")
            BitmapFactory.decodeStream(input, null, bounds)
        }
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE * 2) sample *= 2
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return BitmapFactory.decodeStream(contentResolver.openInputStream(uri), null, options)
                ?: throw IOException("فشل فك ترميز الصورة")
        }
        throw IOException("تعذر فتح الصورة")
    }

    private fun extractFrame() {
        val uri = videoUri ?: run { toast("اختر فيديو أولاً"); return }
        val seconds = timeInput?.text?.toString()?.toFloatOrNull() ?: 1f
        setStatus("جارٍ استخراج الإطار…")
        executor.execute {
            var retriever: MediaMetadataRetriever? = null
            try {
                retriever = MediaMetadataRetriever()
                retriever.setDataSource(this, uri)
                val frame = retriever.getFrameAtTime((seconds * 1_000_000).toLong())
                if (frame == null) throw IOException("تعذر استخراج الإطار")
                val side = max(frame.width, frame.height)
                val scaled = if (side > MAX_SIDE) {
                    val ratio = MAX_SIDE.toFloat() / side
                    Bitmap.createScaledBitmap(frame, (frame.width * ratio).toInt(), (frame.height * ratio).toInt(), true)
                } else frame
                handler.post {
                    source = scaled
                    result = null
                    originalView?.setImageBitmap(scaled)
                    resultView?.setImageDrawable(null)
                    saveButton?.isEnabled = false
                    setStatus("تم استخراج الإطار: ${scaled.width} × ${scaled.height}")
                }
            } catch (e: Exception) {
                handler.post { setStatus("تعذر استخراج الإطار: ${e.message}") }
            } finally {
                try { retriever?.release() } catch (_: Exception) {}
            }
        }
    }

    private fun enhance() {
        val bitmap = source ?: run { toast("اختر صورة أو استخرج إطاراً أولاً"); return }
        if (!busy.compareAndSet(false, true)) return
        result = null
        resultView?.setImageDrawable(null)
        saveButton?.isEnabled = false
        progressView?.progress = 0
        setStatus("جارٍ تهيئة النموذج…")
        executor.execute {
            try {
                val model = ModelManager.ensureModel(this) { p ->
                    handler.post { progressView?.progress = p }
                }
                handler.post { setStatus("جارٍ التحسين ×4…") }
                val upscaler = ImageUpscaler(model)
                val enhanced = upscaler.upscale(bitmap) { p ->
                    handler.post { progressView?.progress = p }
                }
                val backend = upscaler.backendName
                upscaler.close()
                handler.post {
                    result = enhanced
                    resultView?.setImageBitmap(enhanced)
                    saveButton?.isEnabled = true
                    setStatus("اكتمل التحسين ×4 — المحرك: $backend")
                }
            } catch (e: Exception) {
                handler.post { setStatus("فشلت المعالجة: ${e.message}") }
            } finally {
                busy.set(false)
            }
        }
    }

    private fun saveResult() {
        val bitmap = result ?: return
        executor.execute {
            try {
                val name = "MNG_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".png"
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MNG")
                }
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("تعذر إنشاء الملف")
                contentResolver.openOutputStream(uri)?.use { stream ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw IOException("تعذر الحفظ")
                } ?: throw IOException("تعذر فتح الملف")
                handler.post {
                    saveButton?.isEnabled = false
                    setStatus("تم الحفظ في المعرض: $name")
                    toast("تم حفظ الصورة")
                }
            } catch (e: Exception) {
                handler.post { setStatus("تعذر الحفظ: ${e.message}") }
            }
        }
    }

    private fun setStatus(value: String) { statusView?.text = value }
    private fun preview() = ImageView(this).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        adjustViewBounds = true
        minimumHeight = dp(150)
        setBackgroundColor(0xFF0B101A.toInt())
        setPadding(dp(4), dp(4), dp(4), dp(4))
    }
    private fun navButton(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        textSize = 11f
        isAllCaps = false
        minWidth = 0
        setTextColor(Color.WHITE)
        backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF293449.toInt())
        setOnClickListener { action() }
        setPadding(dp(2), 0, dp(2), 0)
    }
    private fun actionButton(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        setTextColor(Color.WHITE)
        backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF6845C7.toInt())
        setOnClickListener { action() }
    }
    private fun secondaryButton(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        setTextColor(Color.WHITE)
        backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF293449.toInt())
        setOnClickListener { action() }
    }
    private fun textView(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.RIGHT
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(dp(2).toFloat(), 1f)
    }
    private fun panel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(0xFF101725.toInt(), 18)
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), 0xFF27334A.toInt())
    }
    private fun space(height: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(height)) }
    private fun weighted() = LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(2); marginEnd = dp(2) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
