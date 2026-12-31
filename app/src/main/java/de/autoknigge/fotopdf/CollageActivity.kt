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
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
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
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowCompat
import java.io.BufferedOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Collage aus bis zu 6 Fotos (oder ein einzelnes Foto) mit Format, Abstand, Hintergrund und Beschriftung. */
class CollageActivity : AppCompatActivity() {

    /** Kante: -1 = 0, -2 = 1, sonst Index in sp (verschiebbare Trennlinie). */
    private class Div(val vertical: Boolean, val p: Int, val a: Int, val b: Int)
    private class Lay(
        val label: String, val defaults: FloatArray, val cells: List<IntArray>,
        val divs: List<Div>, val minGap: List<Pair<Int, Int>> = emptyList()
    )
    private class Fmt(val label: String, val ratio: Float) // Breite / Höhe

    private companion object {
        const val Z = -1
        const val O = -2
        const val MIN_PART = 0.12f
    }

    private val layouts = listOf(
        Lay("1 Foto", floatArrayOf(), listOf(intArrayOf(Z, O, Z, O)), emptyList()),
        Lay(
            "2 nebeneinander", floatArrayOf(.5f),
            listOf(intArrayOf(Z, 0, Z, O), intArrayOf(0, O, Z, O)), listOf(Div(true, 0, Z, O))
        ),
        Lay(
            "2 übereinander", floatArrayOf(.5f),
            listOf(intArrayOf(Z, O, Z, 0), intArrayOf(Z, O, 0, O)), listOf(Div(false, 0, Z, O))
        ),
        Lay(
            "3: eins groß", floatArrayOf(.5f, .5f),
            listOf(intArrayOf(Z, O, Z, 0), intArrayOf(Z, 1, 0, O), intArrayOf(1, O, 0, O)),
            listOf(Div(false, 0, Z, O), Div(true, 1, 0, O))
        ),
        Lay(
            "3 nebeneinander", floatArrayOf(1f / 3f, 2f / 3f),
            listOf(intArrayOf(Z, 0, Z, O), intArrayOf(0, 1, Z, O), intArrayOf(1, O, Z, O)),
            listOf(Div(true, 0, Z, O), Div(true, 1, Z, O)), listOf(0 to 1)
        ),
        Lay(
            "4 im Raster", floatArrayOf(.5f, .5f),
            listOf(intArrayOf(Z, 0, Z, 1), intArrayOf(0, O, Z, 1), intArrayOf(Z, 0, 1, O), intArrayOf(0, O, 1, O)),
            listOf(Div(true, 0, Z, O), Div(false, 1, Z, O))
        ),
        Lay(
            "5 Fotos", floatArrayOf(.5f, .5f, 1f / 3f, 2f / 3f),
            listOf(
                intArrayOf(Z, 1, Z, 0), intArrayOf(1, O, Z, 0),
                intArrayOf(Z, 2, 0, O), intArrayOf(2, 3, 0, O), intArrayOf(3, O, 0, O)
            ),
            listOf(Div(false, 0, Z, O), Div(true, 1, Z, 0), Div(true, 2, 0, O), Div(true, 3, 0, O)), listOf(2 to 3)
        ),
        Lay(
            "6 im Raster", floatArrayOf(.5f, 1f / 3f, 2f / 3f),
            listOf(
                intArrayOf(Z, 0, Z, 1), intArrayOf(0, O, Z, 1),
                intArrayOf(Z, 0, 1, 2), intArrayOf(0, O, 1, 2),
                intArrayOf(Z, 0, 2, O), intArrayOf(0, O, 2, O)
            ),
            listOf(Div(true, 0, Z, O), Div(false, 1, Z, O), Div(false, 2, Z, O)), listOf(1 to 2)
        )
    )

    private val formats = listOf(
        Fmt("1:1", 1f), Fmt("4:5 (Instagram)", 0.8f), Fmt("5:4", 1.25f), Fmt("3:2", 1.5f),
        Fmt("2:3", 2f / 3f), Fmt("16:9", 16f / 9f), Fmt("9:16 (Status)", 9f / 16f), Fmt("A4 hoch", 210f / 297f)
    )

    private val gaps = listOf("Kein" to 0f, "Dünn" to 0.01f, "Mittel" to 0.025f, "Breit" to 0.05f)

    private val corners = listOf("Eckig" to 0f, "Leicht" to 0.06f, "Rund" to 0.15f, "Sehr rund" to 0.32f)
    private val frames = listOf("Kein" to 0, "Weiß" to 0xFFFFFFFF.toInt(), "Schwarz" to 0xFF111111.toInt(), "Gold" to 0xFFD4AF37.toInt())
    private var cornerIndex = 0
    private var frameIndex = 0
    private val cornerViews = ArrayList<TextView>()
    private val frameViews = ArrayList<TextView>()

    private val bgColors = listOf(
        0xFFFFFFFF.toInt(), 0xFFF3EFE0.toInt(), 0xFF111111.toInt(), 0xFFD4AF37.toInt(),
        0xFF1F4D3A.toInt(), 0xFF6B4A2F.toInt(), 0xFFA63D2F.toInt()
    )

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
    private val textLayer = TextLayer()
    private var lastTextRect: RectF? = null
    private var dragText = false
    private var reorder = false
    private var reorderFrom = -1
    private var reorderTo = -1
    private var reorderPt: FloatArray? = null
    private val longPress = Runnable {
        if (dragCell >= 0 && dragCell < photos.size && photos.size > 1 && !moved && !multi && !dragText && dragDiv == null) {
            reorder = true
            reorderFrom = dragCell
            reorderTo = dragCell
            reorderPt = toBmp(downX, downY)
            preview.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            refresh()
        }
    }
    private var sp = layouts[1].defaults.copyOf()
    private val zoom = FloatArray(6) { 1f }
    private val panX = FloatArray(6)
    private val panY = FloatArray(6)

    // Touch-Zustand
    private var dragDiv: Div? = null
    private var dragCell = -1
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var multi = false
    private lateinit var scaler: ScaleGestureDetector
    private var pendingCell = -1
    private var busy = false

    private val layoutViews = ArrayList<TextView>()
    private val formatViews = ArrayList<TextView>()
    private val gapViews = ArrayList<TextView>()
    private val styleViews = ArrayList<TextView>()
    private val fontViews = ArrayList<TextView>()
    private val bgDots = ArrayList<View>()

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

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        scaler = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val i = dragCell
                if (dragText) {
                    textLayer.size = (textLayer.size * d.scaleFactor).coerceIn(0.02f, 0.3f)
                    refresh()
                } else if (i >= 0 && i < photos.size) {
                    zoom[i] = (zoom[i] * d.scaleFactor).coerceIn(1f, 4f)
                    clampPan(i)
                    refresh()
                }
                return true
            }
        })
        preview.setOnTouchListener { v, ev ->
            scaler.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    downX = ev.x; downY = ev.y; lastX = ev.x; lastY = ev.y
                    moved = false; multi = false
                    dragText = textHit(ev.x, ev.y)
                    dragDiv = if (dragText) null else hitDivider(ev.x, ev.y)
                    dragCell = if (dragText || dragDiv != null) -1 else cellAt(ev.x, ev.y)
                    reorder = false
                    v.removeCallbacks(longPress)
                    if (dragCell >= 0) v.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    v.removeCallbacks(longPress)
                    if (reorder) { reorder = false; reorderFrom = -1; reorderTo = -1; reorderPt = null; refresh() }
                    multi = true; moved = true
                    if (!dragText && ev.pointerCount >= 2) {
                        val mx = (ev.getX(0) + ev.getX(1)) / 2f
                        val my = (ev.getY(0) + ev.getY(1)) / 2f
                        if (textHit(ev.getX(0), ev.getY(0)) || textHit(ev.getX(1), ev.getY(1)) || textHit(mx, my)) {
                            dragText = true; dragDiv = null; dragCell = -1
                        }
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (reorder) {
                        reorderPt = toBmp(ev.x, ev.y)
                        reorderTo = cellAt(ev.x, ev.y)
                        refresh()
                    } else if (!multi) {
                        if (!moved && hypot(ev.x - downX, ev.y - downY) > slop) { moved = true; v.removeCallbacks(longPress) }
                        if (moved) {
                            val dd = dragDiv
                            if (dragText) moveText(ev.x - lastX, ev.y - lastY)
                            else if (dd != null) moveDivider(dd, ev.x, ev.y)
                            else if (dragCell >= 0) panCell(dragCell, ev.x - lastX, ev.y - lastY)
                        }
                    }
                    lastX = ev.x; lastY = ev.y
                }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(longPress)
                    if (reorder) {
                        val a = reorderFrom
                        val b = reorderTo
                        if (a >= 0 && b >= 0 && a != b && a < photos.size && b < photos.size) swapCells(a, b)
                        reorder = false; reorderFrom = -1; reorderTo = -1; reorderPt = null
                        refresh()
                    } else if (!moved && !multi && !dragText && dragDiv == null && dragCell >= 0) {
                        pendingCell = dragCell
                        cellPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    v.performClick()
                    dragDiv = null; dragCell = -1; multi = false; dragText = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(longPress)
                    if (reorder) { reorder = false; reorderFrom = -1; reorderTo = -1; reorderPt = null; refresh() }
                    dragDiv = null; dragCell = -1; multi = false; dragText = false
                }
            }
            true
        }
        etText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { textLayer.text = s?.toString().orEmpty(); refresh() }
        })

        chips(R.id.llLayouts, layouts.map { it.label }, layoutViews, { layIndex }) { setLayout(it); refresh() }
        chips(R.id.llFormats, formats.map { it.label }, formatViews, { fmtIndex }) { fmtIndex = it; refresh() }
        chips(R.id.llGaps, gaps.map { it.first }, gapViews, { gapIndex }) { gapIndex = it; refresh() }
        chips(R.id.llCorners, corners.map { it.first }, cornerViews, { cornerIndex }) { cornerIndex = it; refresh() }
        chips(R.id.llFrames, frames.map { it.first }, frameViews, { frameIndex }) { frameIndex = it; refresh() }
        dots(R.id.llBg, bgColors, bgDots, { bgIndex }) { bgIndex = it; refresh() }
        chips(R.id.llTextFont, Fonts.names, fontViews, { textLayer.font }) { textLayer.font = it; refresh() }
        fontViews.forEachIndexed { i, v -> v.typeface = Fonts.face(this, i) }
        chips(R.id.llTextStyle, TextDraw.styleNames, styleViews, { textLayer.style }) { textLayer.style = it; refresh() }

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
                    setLayout(when (list.size) { 1 -> 0; 2 -> 1; 3 -> 3; 4 -> 5; else -> 6 })
                    zoom.fill(1f); panX.fill(0f); panY.fill(0f)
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
                    if (cell < 6) { zoom[cell] = 1f; panX[cell] = 0f; panY[cell] = 0f }
                    refresh()
                }
            }
        }
    }

    private fun setLayout(i: Int) {
        layIndex = i
        sp = layouts[i].defaults.copyOf()
        syncChips()
    }

    private fun edge(e: Int): Float = when (e) { Z -> 0f; O -> 1f; else -> sp[e] }

    private fun gapPx(w: Int, h: Int) = gaps[gapIndex].second * min(w, h)

    private fun areaOf(w: Int, h: Int): RectF {
        val g = gapPx(w, h)
        return RectF(g / 2f, g / 2f, w - g / 2f, h - g / 2f)
    }

    private fun cellRaw(i: Int, w: Int, h: Int): RectF {
        val e = layouts[layIndex].cells[i]
        val a = areaOf(w, h)
        return RectF(
            a.left + edge(e[0]) * a.width(), a.top + edge(e[2]) * a.height(),
            a.left + edge(e[1]) * a.width(), a.top + edge(e[3]) * a.height()
        )
    }

    private fun cellRect(i: Int, w: Int, h: Int): RectF {
        val r = cellRaw(i, w, h)
        val g = gapPx(w, h)
        r.inset(g / 2f, g / 2f)
        return r
    }

    /** Bildschirmpunkt der Vorschau -> Pixel der Vorschau-Grafik (x, y, Maßstab). */
    private fun toBmp(x: Float, y: Float): FloatArray? {
        previewBmp ?: return null
        val m = FloatArray(9)
        preview.imageMatrix.getValues(m)
        val sc = m[0]
        if (sc <= 0f) return null
        return floatArrayOf((x - m[2]) / sc, (y - m[5]) / sc, sc)
    }

    private fun cellAt(x: Float, y: Float): Int {
        val bmp = previewBmp ?: return -1
        val p = toBmp(x, y) ?: return -1
        for (i in layouts[layIndex].cells.indices) {
            if (cellRaw(i, bmp.width, bmp.height).contains(p[0], p[1])) return i
        }
        return -1
    }

    private fun swapCells(a: Int, b: Int) {
        val t = photos[a]; photos[a] = photos[b]; photos[b] = t
        val z = zoom[a]; zoom[a] = zoom[b]; zoom[b] = z
        val px = panX[a]; panX[a] = panX[b]; panX[b] = px
        val py = panY[a]; panY[a] = panY[b]; panY[b] = py
    }

    private fun drawReorder(c: Canvas, w: Int, h: Int) {
        val from = reorderFrom
        if (from < 0 || from >= photos.size) return
        val dim = Paint().apply { color = 0x88000000.toInt() }
        c.drawRect(cellRect(from, w, h), dim)
        val to = reorderTo
        val sw = min(w, h) * 0.012f
        if (to >= 0 && to != from && to < photos.size) {
            val hl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD4AF37.toInt(); style = Paint.Style.STROKE; strokeWidth = sw * 1.6f }
            val r = cellRect(to, w, h)
            r.inset(sw, sw)
            c.drawRect(r, hl)
        }
        val pt = reorderPt ?: return
        val src = cellRect(from, w, h)
        val fw = src.width() * 0.55f
        val fh = src.height() * 0.55f
        val dst = RectF(pt[0] - fw / 2f, pt[1] - fh / 2f, pt[0] + fw / 2f, pt[1] + fh / 2f)
        val ap = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = 215 }
        drawCover(c, photos[from], dst, ap, zoom[from], panX[from], panY[from])
        val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = sw }
        c.drawRect(dst, bp)
    }

    private fun textHit(x: Float, y: Float): Boolean {
        val r = lastTextRect ?: return false
        val p = toBmp(x, y) ?: return false
        val tol = dp(26) / p[2]
        return RectF(r).apply { inset(-tol, -tol) }.contains(p[0], p[1])
    }

    private fun moveText(dx: Float, dy: Float) {
        val bmp = previewBmp ?: return
        val p = toBmp(0f, 0f) ?: return
        textLayer.cx = (textLayer.cx + dx / p[2] / bmp.width).coerceIn(0f, 1f)
        textLayer.cy = (textLayer.cy + dy / p[2] / bmp.height).coerceIn(0f, 1f)
        refresh()
    }

    private fun hitDivider(x: Float, y: Float): Div? {
        val bmp = previewBmp ?: return null
        val p = toBmp(x, y) ?: return null
        val w = bmp.width
        val h = bmp.height
        val a = areaOf(w, h)
        val tol = dp(24) / p[2]
        var best: Div? = null
        var bestD = Float.MAX_VALUE
        for (d in layouts[layIndex].divs) {
            val pos: Float
            val d1: Float
            val s0: Float
            val s1: Float
            val q: Float
            if (d.vertical) {
                pos = a.left + sp[d.p] * a.width(); d1 = abs(p[0] - pos)
                s0 = a.top + edge(d.a) * a.height(); s1 = a.top + edge(d.b) * a.height(); q = p[1]
            } else {
                pos = a.top + sp[d.p] * a.height(); d1 = abs(p[1] - pos)
                s0 = a.left + edge(d.a) * a.width(); s1 = a.left + edge(d.b) * a.width(); q = p[0]
            }
            if (d1 <= tol && q >= s0 - tol && q <= s1 + tol && d1 < bestD) { best = d; bestD = d1 }
        }
        return best
    }

    private fun moveDivider(d: Div, x: Float, y: Float) {
        val bmp = previewBmp ?: return
        val p = toBmp(x, y) ?: return
        val a = areaOf(bmp.width, bmp.height)
        var n = if (d.vertical) (p[0] - a.left) / a.width() else (p[1] - a.top) / a.height()
        n = n.coerceIn(MIN_PART, 1f - MIN_PART)
        for ((lo, hi) in layouts[layIndex].minGap) {
            if (d.p == lo) n = min(n, sp[hi] - MIN_PART)
            if (d.p == hi) n = max(n, sp[lo] + MIN_PART)
        }
        sp[d.p] = n
        refresh()
    }

    private fun coverScale(i: Int, dst: RectF): Float {
        val src = photos[i]
        return max(dst.width() / src.width, dst.height() / src.height) * zoom[i]
    }

    private fun clampPan(i: Int) {
        panX[i] = panX[i].coerceIn(-1f, 1f)
        panY[i] = panY[i].coerceIn(-1f, 1f)
    }

    private fun panCell(i: Int, dx: Float, dy: Float) {
        if (i >= photos.size) return
        val bmp = previewBmp ?: return
        val p = toBmp(0f, 0f) ?: return
        val src = photos[i]
        val dst = cellRect(i, bmp.width, bmp.height)
        val cs = coverScale(i, dst)
        val rangeX = (src.width - dst.width() / cs) / 2f
        val rangeY = (src.height - dst.height() / cs) / 2f
        if (rangeX > 0.5f) panX[i] -= (dx / p[2]) / cs / rangeX
        if (rangeY > 0.5f) panY[i] -= (dy / p[2]) / cs / rangeY
        clampPan(i)
        refresh()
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
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        layouts[layIndex].cells.indices.forEach { i ->
            val r = cellRect(i, w, h)
            val src = photos.getOrNull(i)
            if (src != null) {
                val rad = corners[cornerIndex].second * min(r.width(), r.height())
                if (rad > 0f) {
                    c.save()
                    c.clipPath(android.graphics.Path().apply { addRoundRect(r, rad, rad, android.graphics.Path.Direction.CW) })
                }
                drawCover(c, src, r, paint, zoom[i], panX[i], panY[i])
                if (rad > 0f) c.restore()
                if (frameIndex > 0) {
                    val sw = min(w, h) * 0.008f
                    val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE; strokeWidth = sw; color = frames[frameIndex].second
                    }
                    val ir = RectF(r.left + sw / 2f, r.top + sw / 2f, r.right - sw / 2f, r.bottom - sw / 2f)
                    c.drawRoundRect(ir, rad, rad, fp)
                }
            } else if (forPreview) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33888888 }
                c.drawRect(r, p)
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xAAFFFFFF.toInt(); textSize = min(r.width(), r.height()) * 0.4f; textAlign = Paint.Align.CENTER
                }
                c.drawText("+", r.centerX(), r.centerY() + tp.textSize / 3f, tp)
            }
        }
        if (forPreview && reorderFrom >= 0) drawReorder(c, w, h)
        val tr = TextDraw.draw(c, this, textLayer, w, h)
        if (forPreview) { lastTextRect = tr; drawHandles(c, w, h) }
        return bmp
    }

    /** Griffe an den verschiebbaren Trennlinien (nur in der Vorschau, nicht im gespeicherten Bild). */
    private fun drawHandles(c: Canvas, w: Int, h: Int) {
        val a = areaOf(w, h)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEEFFFFFF.toInt() }
        val edgeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF2E2108.toInt(); style = Paint.Style.STROKE; strokeWidth = min(w, h) * 0.004f
        }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); strokeWidth = min(w, h) * 0.003f }
        val th = min(w, h) * 0.014f
        val len = min(w, h) * 0.07f
        for (d in layouts[layIndex].divs) {
            if (d.vertical) {
                val x = a.left + sp[d.p] * a.width()
                val y0 = a.top + edge(d.a) * a.height()
                val y1 = a.top + edge(d.b) * a.height()
                c.drawLine(x, y0, x, y1, line)
                val r = RectF(x - th, (y0 + y1) / 2f - len, x + th, (y0 + y1) / 2f + len)
                c.drawRoundRect(r, th, th, fill); c.drawRoundRect(r, th, th, edgeP)
            } else {
                val y = a.top + sp[d.p] * a.height()
                val x0 = a.left + edge(d.a) * a.width()
                val x1 = a.left + edge(d.b) * a.width()
                c.drawLine(x0, y, x1, y, line)
                val r = RectF((x0 + x1) / 2f - len, y - th, (x0 + x1) / 2f + len, y + th)
                c.drawRoundRect(r, th, th, fill); c.drawRoundRect(r, th, th, edgeP)
            }
        }
    }

    /** Foto füllt das Feld; zoom >= 1 vergrößert, pan (-1..1) verschiebt den sichtbaren Ausschnitt. */
    private fun drawCover(c: Canvas, src: Bitmap, dst: RectF, paint: Paint, zoom: Float, px: Float, py: Float) {
        if (dst.width() <= 0f || dst.height() <= 0f) return
        val sc = max(dst.width() / src.width, dst.height() / src.height) * zoom
        val sw = min(src.width.toFloat(), dst.width() / sc)
        val sh = min(src.height.toFloat(), dst.height() / sc)
        val left = ((src.width - sw) * (px + 1f) / 2f).coerceIn(0f, src.width - sw)
        val top = ((src.height - sh) * (py + 1f) / 2f).coerceIn(0f, src.height - sh)
        c.drawBitmap(src, Rect(left.toInt(), top.toInt(), (left + sw).toInt(), (top + sh).toInt()), dst, paint)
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
