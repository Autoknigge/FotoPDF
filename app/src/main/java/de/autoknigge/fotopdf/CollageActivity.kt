package de.autoknigge.fotopdf

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.Editable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import java.io.BufferedOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/** Collage aus bis zu 6 Fotos (oder ein einzelnes Foto) mit Format, Abstand, Hintergrund und Beschriftung. */
class CollageActivity : AppCompatActivity() {

    private class Lay(val label: String, val cells: List<RectF>)
    private class Fmt(val label: String, val ratio: Float) // Breite / Höhe

    private val layouts = listOf(
        Lay("1 Foto", listOf(RectF(0f, 0f, 1f, 1f))),
        Lay("2 nebeneinander", listOf(RectF(0f, 0f, .5f, 1f), RectF(.5f, 0f, 1f, 1f))),
        Lay("2 übereinander", listOf(RectF(0f, 0f, 1f, .5f), RectF(0f, .5f, 1f, 1f))),
        Lay("3: eins groß", listOf(RectF(0f, 0f, 1f, .5f), RectF(0f, .5f, .5f, 1f), RectF(.5f, .5f, 1f, 1f))),
        Lay(
            "3 nebeneinander",
            listOf(RectF(0f, 0f, 1f / 3f, 1f), RectF(1f / 3f, 0f, 2f / 3f, 1f), RectF(2f / 3f, 0f, 1f, 1f))
        ),
        Lay(
            "4 im Raster",
            listOf(RectF(0f, 0f, .5f, .5f), RectF(.5f, 0f, 1f, .5f), RectF(0f, .5f, .5f, 1f), RectF(.5f, .5f, 1f, 1f))
        ),
        Lay(
            "6 im Raster",
            listOf(
                RectF(0f, 0f, .5f, 1f / 3f), RectF(.5f, 0f, 1f, 1f / 3f),
                RectF(0f, 1f / 3f, .5f, 2f / 3f), RectF(.5f, 1f / 3f, 1f, 2f / 3f),
                RectF(0f, 2f / 3f, .5f, 1f), RectF(.5f, 2f / 3f, 1f, 1f)
            )
        )
    )

    private val formats = listOf(
        Fmt("1:1", 1f), Fmt("4:5 (Instagram)", 0.8f), Fmt("5:4", 1.25f), Fmt("3:2", 1.5f),
        Fmt("2:3", 2f / 3f), Fmt("16:9", 16f / 9f), Fmt("9:16 (Status)", 9f / 16f), Fmt("A4 hoch", 210f / 297f)
    )

    private val gaps = listOf("Kein" to 0f, "Dünn" to 0.01f, "Mittel" to 0.025f, "Breit" to 0.05f)

    private val bgColors = listOf(
        0xFFFFFFFF.toInt(), 0xFFF3EFE0.toInt(), 0xFF111111.toInt(), 0xFFD4AF37.toInt(),
        0xFF1F4D3A.toInt(), 0xFF6B4A2F.toInt(), 0xFFA63D2F.toInt()
    )
    private val textColors = listOf(0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFFD4AF37.toInt(), 0xFFE53935.toInt())
    private val textPositions = listOf("Oben", "Mitte", "Unten")
    private val textSizes = listOf("Klein" to 0.04f, "Mittel" to 0.065f, "Groß" to 0.1f)

    private lateinit var adManager: AdManager
    private lateinit var preview: ImageView
    private lateinit var etText: EditText
    private val worker = Executors.newSingleThreadExecutor()

    private val photos = ArrayList<Bitmap>()
    private var previewBmp: Bitmap? = null
    private var layIndex = 1
    private var fmtIndex = 0
    private var gapIndex = 2
    private var bgIndex = 2
    private var posIndex = 2
    private var sizeIndex = 1
    private var textColorIndex = 0
    private var pendingCell = -1
    private var busy = false

    private val layoutViews = ArrayList<TextView>()
    private val formatViews = ArrayList<TextView>()
    private val gapViews = ArrayList<TextView>()
    private val posViews = ArrayList<TextView>()
    private val sizeViews = ArrayList<TextView>()
    private val bgDots = ArrayList<View>()
    private val textDots = ArrayList<View>()

    private val multiPicker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { uris ->
        if (uris.isNotEmpty()) loadAll(uris) else if (photos.isEmpty()) finish()
    }
    private val cellPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val cell = pendingCell
        pendingCell = -1
        if (uri != null && cell >= 0) loadOne(uri, cell)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_collage)
        Ui.insets(findViewById(R.id.root))

        preview = findViewById(R.id.preview)
        etText = findViewById(R.id.etText)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnNew).setOnClickListener { pickAll() }
        findViewById<View>(R.id.btnSave).setOnClickListener { save() }

        preview.setOnTouchListener { v, ev ->
            if (ev.action == MotionEvent.ACTION_UP) {
                tapAt(ev.x, ev.y)
                v.performClick()
            }
            true
        }
        etText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { refresh() }
        })

        chips(R.id.llLayouts, layouts.map { it.label }, layoutViews, { layIndex }) { layIndex = it; refresh() }
        chips(R.id.llFormats, formats.map { it.label }, formatViews, { fmtIndex }) { fmtIndex = it; refresh() }
        chips(R.id.llGaps, gaps.map { it.first }, gapViews, { gapIndex }) { gapIndex = it; refresh() }
        dots(R.id.llBg, bgColors, bgDots, { bgIndex }) { bgIndex = it; refresh() }
        chips(R.id.llTextPos, textPositions, posViews, { posIndex }) { posIndex = it; refresh() }
        chips(R.id.llTextSize, textSizes.map { it.first }, sizeViews, { sizeIndex }) { sizeIndex = it; refresh() }
        dots(R.id.llTextColor, textColors, textDots, { textColorIndex }) { textColorIndex = it; refresh() }

        adManager = AdManager(this, findViewById<FrameLayout>(R.id.adContainer), null)
        Intro.run(this) { adManager.start() }

        if (savedInstanceState == null) pickAll()
    }

    override fun onPause() {
        adManager.pause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        adManager.resume()
    }

    override fun onDestroy() {
        adManager.destroy()
        worker.shutdown()
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ---------- Fotos ----------

    private fun pickAll() {
        multiPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun loadAll(uris: List<Uri>) {
        worker.execute {
            val list = ArrayList<Bitmap>()
            for (u in uris.take(6)) {
                try {
                    Photos.loadOriented(this, u, 1600)?.let { list.add(it) }
                } catch (e: Exception) {
                } catch (e: OutOfMemoryError) {
                }
            }
            runOnUiThread {
                if (list.isEmpty()) {
                    Toast.makeText(this, "Die Fotos konnten nicht geladen werden.", Toast.LENGTH_LONG).show()
                    if (photos.isEmpty()) finish()
                } else {
                    photos.clear()
                    photos.addAll(list)
                    layIndex = when (list.size) { 1 -> 0; 2 -> 1; 3 -> 3; 4 -> 5; else -> 6 }
                    syncChips()
                    refresh()
                }
            }
        }
    }

    private fun loadOne(uri: Uri, cell: Int) {
        worker.execute {
            val bmp = try {
                Photos.loadOriented(this, uri, 1600)
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
            runOnUiThread {
                if (bmp == null) {
                    Toast.makeText(this, "Das Foto konnte nicht geladen werden.", Toast.LENGTH_LONG).show()
                } else {
                    if (cell < photos.size) photos[cell] = bmp else photos.add(bmp)
                    refresh()
                }
            }
        }
    }

    private fun tapAt(x: Float, y: Float) {
        val bmp = previewBmp ?: return
        val m = FloatArray(9)
        preview.imageMatrix.getValues(m)
        val sc = m[0]
        if (sc <= 0f) return
        val nx = ((x - m[2]) / sc) / bmp.width
        val ny = ((y - m[5]) / sc) / bmp.height
        if (nx < 0f || ny < 0f || nx > 1f || ny > 1f) return
        val cells = layouts[layIndex].cells
        val idx = cells.indexOfFirst { it.contains(nx, ny) }
        if (idx < 0) return
        pendingCell = idx
        cellPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    // ---------- Bedienelemente ----------

    private fun chip(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(8), dp(14), dp(8))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(8) }
        isClickable = true
    }

    private fun styleChip(tv: TextView, selected: Boolean) {
        tv.setBackgroundResource(if (selected) R.drawable.bg_chip_sel else R.drawable.bg_chip)
        tv.setTextColor(if (selected) 0xFF2E2108.toInt() else 0xFFF3EFE0.toInt())
    }

    private fun chips(boxId: Int, labels: List<String>, views: ArrayList<TextView>, current: () -> Int, onSel: (Int) -> Unit) {
        val box = findViewById<LinearLayout>(boxId)
        labels.forEachIndexed { i, l ->
            val c = chip(l)
            c.setOnClickListener {
                onSel(i)
                views.forEachIndexed { idx, v -> styleChip(v, idx == i) }
            }
            box.addView(c)
            views.add(c)
        }
        views.forEachIndexed { i, v -> styleChip(v, i == current()) }
    }

    private fun dotBackground(color: Int, selected: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke(if (selected) dp(3) else dp(1), if (selected) 0xFFD9B954.toInt() else 0x88FFFFFF.toInt())
    }

    private fun dots(boxId: Int, colors: List<Int>, views: ArrayList<View>, current: () -> Int, onSel: (Int) -> Unit) {
        val box = findViewById<LinearLayout>(boxId)
        colors.forEachIndexed { i, col ->
            val v = View(this)
            v.layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(10) }
            v.background = dotBackground(col, i == current())
            v.setOnClickListener {
                onSel(i)
                views.forEachIndexed { idx, dot -> dot.background = dotBackground(colors[idx], idx == i) }
            }
            box.addView(v)
            views.add(v)
        }
    }

    private fun syncChips() {
        layoutViews.forEachIndexed { i, v -> styleChip(v, i == layIndex) }
    }

    // ---------- Zeichnen ----------

    private fun refresh() {
        try {
            val bmp = render(1000, true)
            val old = previewBmp
            previewBmp = bmp
            preview.setImageBitmap(bmp)
            if (old != null && old !== bmp) old.recycle()
        } catch (e: OutOfMemoryError) {
            Toast.makeText(this, "Zu wenig Speicher für die Vorschau.", Toast.LENGTH_SHORT).show()
        }
    }

    /** Collage in der gewünschten Größe zeichnen (longSide = lange Seite in Pixeln). */
    private fun render(longSide: Int, forPreview: Boolean): Bitmap {
        val ratio = formats[fmtIndex].ratio
        val w: Int
        val h: Int
        if (ratio >= 1f) { w = longSide; h = max(1, (longSide / ratio).toInt()) }
        else { h = longSide; w = max(1, (longSide * ratio).toInt()) }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(bgColors[bgIndex])
        val g = gaps[gapIndex].second * min(w, h)
        val area = RectF(g / 2f, g / 2f, w - g / 2f, h - g / 2f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        layouts[layIndex].cells.forEachIndexed { i, n ->
            val r = RectF(
                area.left + n.left * area.width(), area.top + n.top * area.height(),
                area.left + n.right * area.width(), area.top + n.bottom * area.height()
            )
            r.inset(g / 2f, g / 2f)
            val src = photos.getOrNull(i)
            if (src != null) {
                drawCover(c, src, r, paint)
            } else if (forPreview) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33888888 }
                c.drawRect(r, p)
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xAAFFFFFF.toInt(); textSize = min(r.width(), r.height()) * 0.4f; textAlign = Paint.Align.CENTER
                }
                c.drawText("+", r.centerX(), r.centerY() + tp.textSize / 3f, tp)
            }
        }
        drawText(c, w, h)
        return bmp
    }

    /** Foto füllt das Feld, überstehende Ränder werden mittig abgeschnitten. */
    private fun drawCover(c: Canvas, src: Bitmap, dst: RectF, paint: Paint) {
        if (dst.width() <= 0f || dst.height() <= 0f) return
        val sc = max(dst.width() / src.width, dst.height() / src.height)
        val sw = dst.width() / sc
        val sh = dst.height() / sc
        val left = ((src.width - sw) / 2f).toInt()
        val top = ((src.height - sh) / 2f).toInt()
        c.drawBitmap(src, Rect(left, top, (left + sw).toInt(), (top + sh).toInt()), dst, paint)
    }

    private fun drawText(c: Canvas, w: Int, h: Int) {
        val t = etText.text?.toString()?.trim().orEmpty()
        if (t.isEmpty()) return
        val col = textColors[textColorIndex]
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = col
            textSize = w * textSizes[sizeIndex].second
            typeface = Typeface.DEFAULT_BOLD
            val shadow = if (col == 0xFF111111.toInt()) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
            setShadowLayer(w * 0.006f, 0f, 0f, shadow)
        }
        val maxW = (w * 0.9f).toInt()
        val sl = StaticLayout.Builder.obtain(t, 0, t.length, tp, maxW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        val y = when (posIndex) {
            0 -> w * 0.04f
            1 -> (h - sl.height) / 2f
            else -> h - sl.height - w * 0.04f
        }
        c.save()
        c.translate((w - maxW) / 2f, y)
        sl.draw(c)
        c.restore()
    }

    // ---------- Speichern ----------

    private fun save() {
        if (busy || photos.isEmpty()) return
        busy = true
        Toast.makeText(this, "Speichere …", Toast.LENGTH_SHORT).show()
        worker.execute {
            val result = try {
                val out = render(2400, false)
                try {
                    Result.success(writeJpeg(out))
                } finally {
                    out.recycle()
                }
            } catch (t: Throwable) {
                Result.failure(t)
            }
            runOnUiThread {
                busy = false
                result
                    .onSuccess { showDone(it) }
                    .onFailure {
                        Toast.makeText(
                            this, "Speichern fehlgeschlagen: ${it.message ?: "unbekannter Fehler"}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
        }
    }

    private fun writeJpeg(bmp: Bitmap): Uri {
        val name = "Collage_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.GERMANY).format(Date()) + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Fotos zu PDF")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = contentResolver
        val target = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Datei konnte nicht angelegt werden.")
        try {
            val stream = resolver.openOutputStream(target)
                ?: throw IllegalStateException("Datei konnte nicht geschrieben werden.")
            BufferedOutputStream(stream, 64 * 1024).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            resolver.update(target, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            return target
        } catch (t: Throwable) {
            try {
                resolver.delete(target, null, null)
            } catch (ignored: Exception) {
            }
            throw t
        }
    }

    private fun showDone(uri: Uri) {
        AlertDialog.Builder(this)
            .setTitle("Bild gespeichert")
            .setMessage("Du findest es in „Bilder“ im Ordner „Fotos zu PDF“.")
            .setPositiveButton("Teilen") { _, _ ->
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(send, "Bild teilen"))
            }
            .setNeutralButton("In PDF") { _, _ ->
                val toPdf = Intent(this, PdfActivity::class.java).apply {
                    action = Intent.ACTION_SEND
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(toPdf)
            }
            .setNegativeButton("Schließen", null)
            .show()
    }
}
