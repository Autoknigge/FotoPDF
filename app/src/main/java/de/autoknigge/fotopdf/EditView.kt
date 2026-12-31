package de.autoknigge.fotopdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.min

/** Zeigt das bearbeitete Foto, zoom- und verschiebbar, und nimmt Berührungen für Text, Sticker und Zeichnen an. */
class EditView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    companion object {
        const val T_NONE = 0
        const val T_TEXT = 1
        const val T_STICKER = 2
        const val T_DRAW = 3
        const val T_BRUSH = 4
    }

    var state: EditState = EditState()
    var tool = T_NONE
    var drawKind = 0 // 0 Stift, 1 Pfeil, 2 Kreis, 3 Rechteck, 4 Verpixeln
    var drawColor = 0xFFE53935.toInt()
    var drawWidth = 0.008f
    var selText = -1
    var selSticker = -1
    var onOverlay: () -> Unit = {}
    var onBase: () -> Unit = {}
    var onSelect: () -> Unit = {}
    /** phase 0 = Start, 1 = Bewegung, 2 = Ende; Koordinaten relativ zum angezeigten Bild. */
    var onBrush: (Int, Float, Float) -> Unit = { _, _, _ -> }
    var brushFrac = 0.06f
    private var brushing = false
    private var touchBx = 0f
    private var touchBy = 0f

    private var bmp: Bitmap? = null
    private var zoomV = 1f
    private var panX = 0f
    private var panY = 0f
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt(); strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
    }
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    // Touch-Zustand
    private var targetText = -1
    private var targetSticker = -1
    private var curStroke: Stroke? = null
    private var tempRect: RectF? = null
    private var multi = false
    private var lastX = 0f
    private var lastY = 0f
    private var lastFx = 0f
    private var lastFy = 0f
    private var downX = 0f
    private var downY = 0f
    private var movedFar = false

    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            if (targetText >= 0 && targetText < state.texts.size) {
                val t = state.texts[targetText]
                t.size = (t.size * d.scaleFactor).coerceIn(0.02f, 0.35f)
                onOverlay()
            } else if (targetSticker >= 0 && targetSticker < state.stickers.size) {
                val s = state.stickers[targetSticker]
                s.size = (s.size * d.scaleFactor).coerceIn(0.04f, 0.8f)
                onOverlay()
            } else {
                zoomAround(d.scaleFactor, d.focusX, d.focusY)
            }
            return true
        }
    })

    fun setBitmap(b: Bitmap) {
        val old = bmp
        bmp = b
        invalidate()
        if (old != null && old !== b && !old.isRecycled) old.recycle()
    }

    fun resetView() { zoomV = 1f; panX = 0f; panY = 0f; invalidate() }

    private fun fit(b: Bitmap): Float = min(width.toFloat() / b.width, height.toFloat() / b.height)

    private fun scaleNow(b: Bitmap) = fit(b) * zoomV
    private fun originX(b: Bitmap) = (width - b.width * scaleNow(b)) / 2f + panX
    private fun originY(b: Bitmap) = (height - b.height * scaleNow(b)) / 2f + panY

    private fun zoomAround(f: Float, fx: Float, fy: Float) {
        val b = bmp ?: return
        val oldS = scaleNow(b)
        val bx = (fx - originX(b)) / oldS
        val by = (fy - originY(b)) / oldS
        zoomV = (zoomV * f).coerceIn(1f, 8f)
        val s = scaleNow(b)
        panX = fx - bx * s - (width - b.width * s) / 2f
        panY = fy - by * s - (height - b.height * s) / 2f
        clampPan()
        invalidate()
    }

    private fun clampPan() {
        val b = bmp ?: return
        val s = scaleNow(b)
        val maxX = max0((b.width * s - width) / 2f)
        val maxY = max0((b.height * s - height) / 2f)
        panX = panX.coerceIn(-maxX, maxX)
        panY = panY.coerceIn(-maxY, maxY)
    }

    private fun max0(v: Float) = if (v < 0f) 0f else v

    private fun toBmp(x: Float, y: Float): FloatArray? {
        val b = bmp ?: return null
        val s = scaleNow(b)
        return floatArrayOf((x - originX(b)) / s, (y - originY(b)) / s, s)
    }

    override fun onDraw(canvas: Canvas) {
        val b = bmp ?: return
        val s = scaleNow(b)
        val ox = originX(b)
        val oy = originY(b)
        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(s, s)
        canvas.drawBitmap(b, 0f, 0f, paint)
        canvas.restore()
        val sel = RectF()
        var have = false
        if (tool == T_TEXT && selText in state.texts.indices) {
            EditRender.textRects(context, state, b.width, b.height)[selText]?.let { sel.set(it); have = true }
        } else if (tool == T_STICKER && selSticker in state.stickers.indices) {
            sel.set(EditRender.stickerRect(state.stickers[selSticker], b.width, b.height)); have = true
        }
        if (have) canvas.drawRect(ox + sel.left * s, oy + sel.top * s, ox + sel.right * s, oy + sel.bottom * s, dash)
        if (brushing && tool == T_BRUSH) {
            canvas.drawCircle(ox + touchBx * s, oy + touchBy * s, brushFrac * min(b.width, b.height) * s, dash)
        }
        tempRect?.let {
            canvas.drawRect(ox + it.left * s, oy + it.top * s, ox + it.right * s, oy + it.bottom * s, dash)
        }
    }

    private fun hitText(bx: Float, by: Float, tol: Float): Int {
        val b = bmp ?: return -1
        val rects = EditRender.textRects(context, state, b.width, b.height)
        for (i in rects.indices.reversed()) {
            val r = rects[i] ?: continue
            if (RectF(r).apply { inset(-tol, -tol) }.contains(bx, by)) return i
        }
        return -1
    }

    private fun hitSticker(bx: Float, by: Float, tol: Float): Int {
        val b = bmp ?: return -1
        for (i in state.stickers.indices.reversed()) {
            val r = EditRender.stickerRect(state.stickers[i], b.width, b.height)
            if (RectF(r).apply { inset(-tol, -tol) }.contains(bx, by)) return i
        }
        return -1
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val b = bmp ?: return true
        scaler.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                multi = false; movedFar = false
                downX = ev.x; downY = ev.y; lastX = ev.x; lastY = ev.y
                targetText = -1; targetSticker = -1
                val p = toBmp(ev.x, ev.y) ?: return true
                val tol = 26f * resources.displayMetrics.density / p[2]
                when (tool) {
                    T_TEXT -> {
                        targetText = hitText(p[0], p[1], tol)
                        if (targetText >= 0) { selText = targetText; onSelect(); invalidate() }
                    }
                    T_STICKER -> {
                        targetSticker = hitSticker(p[0], p[1], tol)
                        if (targetSticker >= 0) { selSticker = targetSticker; onSelect(); invalidate() }
                    }
                    T_BRUSH -> {
                        brushing = true
                        touchBx = p[0]; touchBy = p[1]
                        onBrush(0, (p[0] / b.width).coerceIn(0f, 1f), (p[1] / b.height).coerceIn(0f, 1f))
                        invalidate()
                    }
                    T_DRAW -> {
                        val nx = (p[0] / b.width).coerceIn(0f, 1f)
                        val ny = (p[1] / b.height).coerceIn(0f, 1f)
                        if (drawKind == 4) {
                            tempRect = RectF(p[0], p[1], p[0], p[1])
                        } else {
                            val st = Stroke(drawKind, drawColor, drawWidth)
                            st.pts.add(nx); st.pts.add(ny)
                            curStroke = st
                            state.strokes.add(st)
                        }
                        onOverlay()
                    }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multi = true
                if (ev.pointerCount >= 2 && targetText < 0 && targetSticker < 0 && (tool == T_TEXT || tool == T_STICKER)) {
                    // Zwei Finger: trifft einer der beiden oder die Mitte den Text/Sticker, wird dessen Größe geändert
                    val d = resources.displayMetrics.density
                    val xs = floatArrayOf(ev.getX(0), ev.getX(1), (ev.getX(0) + ev.getX(1)) / 2f)
                    val ys = floatArrayOf(ev.getY(0), ev.getY(1), (ev.getY(0) + ev.getY(1)) / 2f)
                    for (k in 0..2) {
                        val q = toBmp(xs[k], ys[k]) ?: continue
                        val tol = 26f * d / q[2]
                        if (tool == T_TEXT) {
                            val hit = hitText(q[0], q[1], tol)
                            if (hit >= 0) { targetText = hit; selText = hit; onSelect(); break }
                        } else {
                            val hit = hitSticker(q[0], q[1], tol)
                            if (hit >= 0) { targetSticker = hit; selSticker = hit; onSelect(); break }
                        }
                    }
                }
                if (brushing) {
                    brushing = false
                    onBrush(2, 0f, 0f)
                }
                // laufendes Zeichnen abbrechen, damit Zoomen nicht malt
                curStroke?.let { state.strokes.remove(it); curStroke = null; onOverlay() }
                tempRect = null
                lastFx = (ev.getX(0) + ev.getX(1)) / 2f
                lastFy = (ev.getY(0) + ev.getY(1)) / 2f
                invalidate()
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // verbleibender Finger soll nicht springen
                val rest = if (ev.actionIndex == 0) 1 else 0
                lastX = ev.getX(rest); lastY = ev.getY(rest)
            }
            MotionEvent.ACTION_MOVE -> {
                if (ev.pointerCount >= 2) {
                    val fx = (ev.getX(0) + ev.getX(1)) / 2f
                    val fy = (ev.getY(0) + ev.getY(1)) / 2f
                    if (targetText < 0 && targetSticker < 0) {
                        panX += fx - lastFx; panY += fy - lastFy
                        clampPan(); invalidate()
                    }
                    lastFx = fx; lastFy = fy
                } else if (!multi) {
                    val dx = ev.x - lastX
                    val dy = ev.y - lastY
                    if (!movedFar && hypot(ev.x - downX, ev.y - downY) > slop) movedFar = true
                    val p = toBmp(ev.x, ev.y)
                    if (targetText in state.texts.indices && movedFar) {
                        val s = scaleNow(b)
                        val t = state.texts[targetText]
                        t.cx = (t.cx + dx / s / b.width).coerceIn(0f, 1f)
                        t.cy = (t.cy + dy / s / b.height).coerceIn(0f, 1f)
                        onOverlay()
                    } else if (targetSticker in state.stickers.indices && movedFar) {
                        val s = scaleNow(b)
                        val t = state.stickers[targetSticker]
                        t.cx = (t.cx + dx / s / b.width).coerceIn(0f, 1f)
                        t.cy = (t.cy + dy / s / b.height).coerceIn(0f, 1f)
                        onOverlay()
                    } else if (tool == T_BRUSH && brushing && p != null) {
                        touchBx = p[0]; touchBy = p[1]
                        onBrush(1, (p[0] / b.width).coerceIn(0f, 1f), (p[1] / b.height).coerceIn(0f, 1f))
                        invalidate()
                    } else if (tool == T_DRAW && p != null) {
                        val nx = (p[0] / b.width).coerceIn(0f, 1f)
                        val ny = (p[1] / b.height).coerceIn(0f, 1f)
                        val cs = curStroke
                        val tr = tempRect
                        if (cs != null) {
                            if (cs.kind == 0) {
                                cs.pts.add(nx); cs.pts.add(ny)
                            } else {
                                while (cs.pts.size > 2) cs.pts.removeAt(cs.pts.size - 1)
                                cs.pts.add(nx); cs.pts.add(ny)
                            }
                            onOverlay()
                        } else if (tr != null) {
                            tr.right = p[0].coerceIn(0f, b.width.toFloat())
                            tr.bottom = p[1].coerceIn(0f, b.height.toFloat())
                            invalidate()
                        }
                    } else if (zoomV > 1.01f && tool != T_DRAW && tool != T_BRUSH) {
                        panX += dx; panY += dy
                        clampPan(); invalidate()
                    }
                    lastX = ev.x; lastY = ev.y
                }
            }
            MotionEvent.ACTION_UP -> {
                if (brushing) { brushing = false; onBrush(2, 0f, 0f); invalidate() }
                val cs = curStroke
                if (cs != null) {
                    if (cs.pts.size >= 4 || cs.kind == 0) state.undo.add(cs) else state.strokes.remove(cs)
                    curStroke = null
                    onOverlay()
                }
                val tr = tempRect
                if (tr != null) {
                    tempRect = null
                    if (kotlin.math.abs(tr.width()) > 12f && kotlin.math.abs(tr.height()) > 12f) {
                        val px = Pix(tr.left / b.width, tr.top / b.height, tr.right / b.width, tr.bottom / b.height)
                        state.pix.add(px); state.undo.add(px)
                        onBase()
                    } else invalidate()
                }
                multi = false; targetText = -1; targetSticker = -1
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (brushing) { brushing = false; onBrush(2, 0f, 0f) }
                curStroke?.let { state.strokes.remove(it) }
                curStroke = null; tempRect = null; multi = false
                targetText = -1; targetSticker = -1
                invalidate()
            }
        }
        return true
    }
}
