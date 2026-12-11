package com.aryandigital.docclean

import android.Manifest
import android.animation.ValueAnimator
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.InputType
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val navy = Color.parseColor("#0B1F4B")
    private val blue = Color.parseColor("#1565FF")
    private val cyan = Color.parseColor("#38BDF8")
    private val pageBg = Color.parseColor("#F4F7FF")
    private val borderGray = Color.parseColor("#CBD5E1")

    private var hindi = false
    private var tempCameraUri: Uri? = null
    private var scanAnimator: ValueAnimator? = null

    private lateinit var btnEn: Button
    private lateinit var btnHi: Button
    private lateinit var btnCamera: Button
    private lateinit var btnGallery: Button

    private lateinit var scannerCard: LinearLayout
    private lateinit var scannerStage: FrameLayout
    private lateinit var sourcePhotoView: ImageView
    private lateinit var scanBeamView: View
    private lateinit var statusText: TextView

    private lateinit var cleanSheetBox: LinearLayout
    private lateinit var cleanPaper: EditText

    private val requestCameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchCamera()
        else toast("Camera permission is needed to take a document photo.")
    }

    private val takePhotoLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { taken ->
        val uri = tempCameraUri
        if (taken && uri != null) {
            runLiveScan(uri)
        }
    }

    private val pickGalleryLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            runLiveScan(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
    }

    override fun onDestroy() {
        stopScanAnimation()
        super.onDestroy()
    }

    // ---------- UI ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun button(label: String, primary: Boolean, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            setTextColor(if (primary) Color.WHITE else navy)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(if (primary) blue else Color.WHITE)
                if (!primary) setStroke(dp(2), blue)
            }
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50)
            ).apply { topMargin = dp(10) }
        }

    private fun buildUi(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(24))
        }

        col.addView(ImageView(this).apply {
            setImageResource(R.drawable.logo)
            adjustViewBounds = true
            contentDescription = "DocClean"
            layoutParams = LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { gravity = Gravity.CENTER_HORIZONTAL }
        })

        col.addView(TextView(this).apply {
            text = "Language / लिखावट की भाषा"
            setTextColor(navy)
            textSize = 14f
            setPadding(0, dp(10), 0, dp(6))
        })

        val langRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnEn = Button(this).apply {
            text = "English"
            isAllCaps = false
            setOnClickListener { setLang(false) }
        }
        btnHi = Button(this).apply {
            text = "हिंदी"
            isAllCaps = false
            setOnClickListener { setLang(true) }
        }
        val half = {
            LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            }
        }
        langRow.addView(btnEn, half())
        langRow.addView(btnHi, half())
        col.addView(langRow)
        setLang(false)

        val pickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            topMargin = dp(8)
        }
        btnCamera = Button(this).apply {
            text = "Take Photo"
            isAllCaps = false
            textSize = 15f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(blue)
            }
            setOnClickListener { openCamera() }
        }
        btnGallery = Button(this).apply {
            text = "From Gallery"
            isAllCaps = false
            textSize = 15f
            setTextColor(navy)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.WHITE)
                setStroke(dp(2), blue)
            }
            setOnClickListener { pickGalleryLauncher.launch("image/*") }
        }
        pickRow.addView(btnCamera, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginEnd = dp(6) })
        pickRow.addView(btnGallery, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginStart = dp(6) })
        col.addView(pickRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })

        // Live top-to-bottom scanner stage
        scannerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.WHITE)
                setStroke(dp(1), borderGray)
            }
        }

        scannerStage = FrameLayout(this).apply {
            clipChildren = true
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#0F172A"))
            }
        }

        sourcePhotoView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(260)
            )
        }
        scannerStage.addView(sourcePhotoView)

        scanBeamView = object : View(this) {
            private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(95, 56, 189, 248)
            }
            private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = cyan
                strokeWidth = dp(3).toFloat()
            }

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val h = height.toFloat()
                val w = width.toFloat()
                canvas.drawRect(RectF(0f, h - dp(24), w, h), glowPaint)
                canvas.drawLine(0f, h - dp(2), w, h - dp(2), linePaint)
            }
        }.apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(28)
            )
        }
        scannerStage.addView(scanBeamView)

        scannerCard.addView(scannerStage, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(260)
        ))

        statusText = TextView(this).apply {
            text = "Scanning document..."
            setTextColor(navy)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(2))
        }
        scannerCard.addView(statusText)

        col.addView(scannerCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) })

        // Clean white paper output
        cleanSheetBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }

        cleanSheetBox.addView(TextView(this).apply {
            text = "Clean White Paper Sheet"
            setTextColor(navy)
            textSize = 15f
            setPadding(0, dp(4), 0, dp(6))
        })

        cleanPaper = EditText(this).apply {
            hint = "Clean text on white paper will appear here..."
            setTextColor(Color.parseColor("#111827"))
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 16f
            gravity = Gravity.TOP or Gravity.START
            minLines = 10
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat()
                setColor(Color.WHITE)
                setStroke(dp(1), Color.parseColor("#94A3B8"))
            }
        }
        cleanSheetBox.addView(cleanPaper, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        cleanSheetBox.addView(button("Download Clean White PDF", true) { savePdf() })
        cleanSheetBox.addView(button("Download TXT", false) { saveTxt() })
        cleanSheetBox.addView(button("Share Clean Text", false) { shareText() })

        col.addView(cleanSheetBox, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) })

        // Footer
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(navy)
            }
        }
        footer.addView(TextView(this).apply {
            text = "Created by Aryan Digital Solutions\nAlways free. Want your own app built?"
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            textSize = 14f
        })
        footer.addView(Button(this).apply {
            text = "Message us on WhatsApp"
            isAllCaps = false
            setTextColor(navy)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.WHITE)
            }
            setOnClickListener { openWhatsApp() }
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(10) })
        col.addView(footer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(24) })

        val scroll = ScrollView(this).apply {
            setBackgroundColor(pageBg)
            clipToPadding = false
            addView(col)
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val b = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        return scroll
    }

    private fun setLang(isHindi: Boolean) {
        hindi = isHindi
        fun style(b: Button, on: Boolean) {
            b.setTextColor(if (on) Color.WHITE else navy)
            b.background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(if (on) blue else Color.WHITE)
                setStroke(dp(2), blue)
            }
        }
        style(btnEn, !isHindi)
        style(btnHi, isHindi)
    }

    private fun setControlsEnabled(enabled: Boolean) {
        btnCamera.isEnabled = enabled
        btnGallery.isEnabled = enabled
        btnEn.isEnabled = enabled
        btnHi.isEnabled = enabled
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    // ---------- Camera & Gallery ----------

    private fun openCamera() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) launchCamera()
        else requestCameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun launchCamera() {
        try {
            val dir = File(cacheDir, "scans").apply { mkdirs() }
            val file = File(dir, "doc_${stamp()}.jpg")
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            tempCameraUri = uri
            takePhotoLauncher.launch(uri)
        } catch (e: Exception) {
            toast("Could not open camera. Try From Gallery.")
        }
    }

    // ---------- Live Scanner + OCR ----------

    private fun startScanAnimation() {
        stopScanAnimation()
        scanBeamView.visibility = View.VISIBLE
        scannerStage.post {
            val maxTravel = (scannerStage.height - scanBeamView.height).coerceAtLeast(1).toFloat()
            scanAnimator = ValueAnimator.ofFloat(0f, maxTravel).apply {
                duration = 1600L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = LinearInterpolator()
                addUpdateListener { anim ->
                    scanBeamView.translationY = anim.animatedValue as Float
                }
                start()
            }
        }
    }

    private fun stopScanAnimation() {
        scanAnimator?.cancel()
        scanAnimator = null
        scanBeamView.visibility = View.GONE
        scanBeamView.translationY = 0f
    }

    private fun runLiveScan(imageUri: Uri) {
        setControlsEnabled(false)
        cleanSheetBox.visibility = View.GONE
        scannerCard.visibility = View.VISIBLE
        statusText.text = if (hindi) "स्कैन हो रहा है... हिंदी टेक्स्ट पढ़ा जा रहा है" else "Scanning from top to bottom & reading text..."

        try {
            val bitmap: Bitmap? = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                val src = android.graphics.ImageDecoder.createSource(contentResolver, imageUri)
                android.graphics.ImageDecoder.decodeBitmap(src)
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(contentResolver, imageUri)
            }
            if (bitmap != null) {
                sourcePhotoView.setImageBitmap(bitmap)
            } else {
                sourcePhotoView.setImageURI(imageUri)
            }
        } catch (_: Exception) {
            sourcePhotoView.setImageURI(imageUri)
        }

        startScanAnimation()

        val recognizer = if (hindi) {
            TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
        } else {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }

        val startTime = System.currentTimeMillis()
        try {
            val inputImage = InputImage.fromFilePath(this, imageUri)
            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    recognizer.close()
                    val elapsed = System.currentTimeMillis() - startTime
                    val waitMore = (1700L - elapsed).coerceAtLeast(0L)
                    scannerStage.postDelayed({
                        stopScanAnimation()
                        setControlsEnabled(true)
                        val cleanText = visionText.text.trim()
                        if (cleanText.isEmpty()) {
                            statusText.text = "No clear text found. Try better light or gallery photo."
                            toast("No text found on the page.")
                        } else {
                            statusText.text = "Scan complete! Ready on clean white paper."
                            cleanPaper.setText(cleanText)
                            cleanSheetBox.visibility = View.VISIBLE
                        }
                    }, waitMore)
                }
                .addOnFailureListener {
                    recognizer.close()
                    stopScanAnimation()
                    setControlsEnabled(true)
                    statusText.text = "Could not read text. Check internet for first-time model download."
                    toast("Could not read text. Try again.")
                }
        } catch (_: Exception) {
            recognizer.close()
            stopScanAnimation()
            setControlsEnabled(true)
            statusText.text = "Could not process image."
            toast("Could not process image.")
        }
    }

    // ---------- Save / Share ----------

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun saveToDownloads(name: String, mime: String, write: (OutputStream) -> Unit): Boolean {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return false
            contentResolver.openOutputStream(uri)?.use(write) ?: return false
            toast("Saved in Downloads: $name")
            true
        } catch (_: Exception) {
            toast("Could not save the file.")
            false
        }
    }

    private fun saveTxt() {
        val text = cleanPaper.text.toString()
        if (text.isBlank()) {
            toast("Nothing to save.")
            return
        }
        saveToDownloads("DocClean_${stamp()}.txt", "text/plain") {
            it.write(text.toByteArray(Charsets.UTF_8))
        }
    }

    private fun savePdf() {
        val text = cleanPaper.text.toString().trim()
        if (text.isEmpty()) {
            toast("Nothing to save.")
            return
        }
        val doc = buildTextPdf(text)
        saveToDownloads("DocClean_${stamp()}.pdf", "application/pdf") { doc.writeTo(it) }
        doc.close()
    }

    private fun buildTextPdf(text: String): PdfDocument {
        val pw = 595
        val ph = 842
        val margin = 48
        val bottom = 64
        val width = pw - 2 * margin
        val contentH = ph - margin - bottom

        val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 13.5f
        }
        val foot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GRAY
            textSize = 9f
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, body, width)
            .setLineSpacing(5f, 1f)
            .build()

        val doc = PdfDocument()
        var line = 0
        var pageNum = 1
        while (line < layout.lineCount) {
            val top = layout.getLineTop(line)
            var end = line
            while (end + 1 < layout.lineCount && layout.getLineBottom(end + 1) - top <= contentH) {
                end++
            }

            val p = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, pageNum).create())
            val c = p.canvas
            c.drawColor(Color.WHITE)
            c.drawText(
                "Created with DocClean - Aryan Digital Solutions",
                margin.toFloat(),
                (ph - 28).toFloat(),
                foot
            )
            c.save()
            c.translate(margin.toFloat(), (margin - top).toFloat())
            c.clipRect(0f, top.toFloat(), width.toFloat(), layout.getLineBottom(end).toFloat())
            layout.draw(c)
            c.restore()
            doc.finishPage(p)

            line = end + 1
            pageNum++
        }
        return doc
    }

    private fun shareText() {
        val text = cleanPaper.text.toString().trim()
        if (text.isEmpty()) {
            toast("Nothing to share.")
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "Share text"))
    }

    private fun openWhatsApp() {
        val msg = Uri.encode("Hello Aryan Digital Solutions, I want an app built.")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/919128692966?text=$msg")))
        } catch (_: Exception) {
            toast("Please message +91 91286 92966")
        }
    }
}
