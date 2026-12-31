package de.autoknigge.fotopdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class Sticker(var emoji: String, var cx: Float = 0.5f, var cy: Float = 0.5f, var size: Float = 0.18f)

/** kind: 0 Stift, 1 Pfeil, 2 Kreis, 3 Rechteck. Punkte normalisiert (x, y, x, y, ...). */
class Stroke(val kind: Int, val color: Int, val width: Float) {
    val pts = ArrayList<Float>()
}

/** Verpixelter Bereich, normalisiert. */
class Pix(var l: Float, var t: Float, var r: Float, var b: Float)

class EditState {
    var rot = 0
    var flip = false
    var angle = 0f
    var bright = 0
    var contrast = 0
    var sat = 0
    var filter = 0
    var frame = 0f
    var frameColor = 0xFFFFFFFF.toInt()
    var radius = 0f
    val texts = ArrayList<TextLayer>()
    val stickers = ArrayList<Sticker>()
    val strokes = ArrayList<Stroke>()
    val pix = ArrayList<Pix>()
    val brushes = ArrayList<Brush>()
    var vignette = 0
    var grain = 0
    var vintage = 0
    var glow = 0
    var tilt = 0
    var tiltPos = 50
    var tiltWidth = 20
    var duo = 0
    val undo = ArrayList<Any>()
}

/** Zuordnung Originalfoto -> gedrehtes/gerade gerichtetes Foto. */
class Geom(val f: Matrix, val inv: Matrix, val pw: Int, val ph: Int, val frame: Int, val scale: Float)

object EditRender {

    fun geom(sw: Int, sh: Int, st: EditState): Geom {
        val m = Matrix()
        if (st.flip) m.postScale(-1f, 1f)
        if (st.rot % 4 != 0) m.postRotate(90f * (st.rot % 4))
        val r = RectF(0f, 0f, sw.toFloat(), sh.toFloat())
        m.mapRect(r)
        val f = Matrix(m)
        f.postTranslate(-r.left, -r.top)
        val pw = Math.round(r.width())
        val ph = Math.round(r.height())
        if (st.angle != 0f) {
            val a = Math.toRadians(abs(st.angle).toDouble())
            val k = (cos(a) + sin(a) * max(pw.toFloat() / ph, ph.toFloat() / pw)).toFloat()
            f.postScale(k, k, pw / 2f, ph / 2f)
            f.postRotate(st.angle, pw / 2f, ph / 2f)
        }
        val inv = Matrix()
        f.invert(inv)
        return Geom(f, inv, pw, ph, (st.frame * min(pw, ph)).toInt(), f.mapRadius(1f))
    }

    val filterNames = listOf(
        "Original", "Schwarzweiß", "Grau hell", "Grau dunkel", "Sepia", "Gold", "Silber", "Warm", "Kalt",
        "Blau", "Gelb", "Grün", "Rosa", "Violett", "Verblasst", "Kräftig", "Negativ",
        "Blau-Gelb", "Comic", "Skizze", "Relief", "3D Rot-Cyan"
    )
    /** Ab diesem Index arbeiten Filter pixelweise (siehe Effects). */
    const val PIXEL_FILTER_FROM = 17

    private fun m(v: FloatArray) = ColorMatrix(v)

    private fun grayTint(rm: Float, gm: Float, bm: Float, ra: Float, ga: Float, ba: Float) = m(
        floatArrayOf(
            .299f * rm, .587f * rm, .114f * rm, 0f, ra,
            .299f * gm, .587f * gm, .114f * gm, 0f, ga,
            .299f * bm, .587f * bm, .114f * bm, 0f, ba,
            0f, 0f, 0f, 1f, 0f
        )
    )

    private fun scaleM(r: Float, g: Float, b: Float, ra: Float, ga: Float, ba: Float) = m(
        floatArrayOf(r, 0f, 0f, 0f, ra, 0f, g, 0f, 0f, ga, 0f, 0f, b, 0f, ba, 0f, 0f, 0f, 1f, 0f)
    )

    private fun contrastM(c: Float, add: Float): ColorMatrix {
        val t = 128f * (1f - c) + add
        return m(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f))
    }

    private fun colorFilter(st: EditState): ColorMatrixColorFilter? {
        val f = if (st.filter in 1 until PIXEL_FILTER_FROM) st.filter else 0
        if (st.bright == 0 && st.contrast == 0 && st.sat == 0 && f == 0) return null
        val cm = ColorMatrix()
        cm.setSaturation((1f + st.sat / 100f).coerceIn(0f, 2f))
        val c = (1f + st.contrast / 100f).coerceIn(0f, 2f)
        val t = 128f * (1f - c) + st.bright * 2.55f
        cm.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)))
        when (f) {
            1 -> cm.postConcat(ColorMatrix().apply { setSaturation(0f) })
            2 -> { cm.postConcat(ColorMatrix().apply { setSaturation(0f) }); cm.postConcat(contrastM(0.8f, 28f)) }
            3 -> { cm.postConcat(ColorMatrix().apply { setSaturation(0f) }); cm.postConcat(contrastM(1.3f, -18f)) }
            4 -> cm.postConcat(
                m(floatArrayOf(.393f, .769f, .189f, 0f, 0f, .349f, .686f, .168f, 0f, 0f, .272f, .534f, .131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
            )
            5 -> cm.postConcat(grayTint(1.22f, 0.98f, 0.45f, 12f, 4f, -6f))
            6 -> { cm.postConcat(grayTint(0.97f, 1f, 1.06f, 0f, 2f, 6f)); cm.postConcat(contrastM(1.12f, 4f)) }
            7 -> cm.postConcat(scaleM(1.1f, 1.02f, .88f, 8f, 0f, -8f))
            8 -> cm.postConcat(scaleM(.9f, 1f, 1.12f, -6f, 0f, 10f))
            9 -> cm.postConcat(scaleM(.78f, .92f, 1.25f, -8f, 0f, 14f))
            10 -> cm.postConcat(scaleM(1.12f, 1.06f, .6f, 10f, 6f, -14f))
            11 -> cm.postConcat(scaleM(.82f, 1.12f, .8f, -6f, 6f, -6f))
            12 -> cm.postConcat(scaleM(1.16f, .86f, 1.06f, 10f, -4f, 6f))
            13 -> cm.postConcat(scaleM(1.05f, .8f, 1.22f, 4f, -6f, 12f))
            14 -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0.75f) })
                cm.postConcat(m(floatArrayOf(.85f, 0f, 0f, 0f, 30f, 0f, .85f, 0f, 0f, 30f, 0f, 0f, .85f, 0f, 30f, 0f, 0f, 0f, 1f, 0f)))
            }
            15 -> { cm.postConcat(ColorMatrix().apply { setSaturation(1.55f) }); cm.postConcat(contrastM(1.15f, 0f)) }
            16 -> cm.postConcat(m(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))
        }
        return ColorMatrixColorFilter(cm)
    }

    /** Kleine Vorschau eines Filters (Mitte des Fotos, quadratisch). */
    fun filterThumb(src: Bitmap, filter: Int, size: Int = 104): Bitmap {
        val side = min(src.width, src.height)
        val crop = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val small = Bitmap.createScaledBitmap(crop, size, size, true)
        if (crop !== src && crop !== small) crop.recycle()
        val tmp = EditState()
        tmp.filter = filter
        val out = base(small, tmp)
        if (small !== out) small.recycle()
        return out
    }

    /** Foto drehen/spiegeln, gerade richten, Farben, Rahmen, Ecken, Verpixeln. */
    fun base(src: Bitmap, st: EditState): Bitmap {
        val m = Matrix()
        if (st.flip) m.postScale(-1f, 1f)
        if (st.rot % 4 != 0) m.postRotate(90f * (st.rot % 4))
        val rotated = if (m.isIdentity) src else Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        val w = rotated.width
        val h = rotated.height

        val photo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        run {
            val c = Canvas(photo)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            p.colorFilter = colorFilter(st)
            if (st.angle != 0f) {
                val a = Math.toRadians(abs(st.angle).toDouble())
                val k = (cos(a) + sin(a) * max(w.toFloat() / h, h.toFloat() / w)).toFloat()
                c.rotate(st.angle, w / 2f, h / 2f)
                c.scale(k, k, w / 2f, h / 2f)
            }
            c.drawBitmap(rotated, 0f, 0f, p)
        }
        if (rotated !== src) rotated.recycle()
        Effects.apply(photo, st)

        val b = (st.frame * min(w, h)).toInt()
        val cw = w + 2 * b
        val ch = h + 2 * b
        val out = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (st.radius > 0f) {
            val r = st.radius * min(cw, ch)
            val path = Path().apply { addRoundRect(RectF(0f, 0f, cw.toFloat(), ch.toFloat()), r, r, Path.Direction.CW) }
            c.clipPath(path)
        }
        if (b > 0) c.drawColor(st.frameColor)
        c.drawBitmap(photo, b.toFloat(), b.toFloat(), null)
        photo.recycle()

        for (px in st.pix) {
            val l = (min(px.l, px.r) * cw).toInt().coerceIn(0, cw - 2)
            val t = (min(px.t, px.b) * ch).toInt().coerceIn(0, ch - 2)
            val rr = (max(px.l, px.r) * cw).toInt().coerceIn(l + 2, cw)
            val bb = (max(px.t, px.b) * ch).toInt().coerceIn(t + 2, ch)
            val rw = rr - l
            val rh = bb - t
            if (rw < 4 || rh < 4) continue
            val sub = Bitmap.createBitmap(out, l, t, rw, rh)
            val block = max(6, min(rw, rh) / 10)
            val small = Bitmap.createScaledBitmap(sub, max(1, rw / block), max(1, rh / block), true)
            val big = Bitmap.createScaledBitmap(small, rw, rh, false)
            c.drawBitmap(big, l.toFloat(), t.toFloat(), null)
            sub.recycle(); small.recycle(); big.recycle()
        }
        return out
    }

    fun textRects(ctx: Context, st: EditState, w: Int, h: Int): List<RectF?> =
        st.texts.map { TextDraw.measure(ctx, it, w, h) }

    fun stickerRect(s: Sticker, w: Int, h: Int): RectF {
        val half = s.size * w * 0.6f
        return RectF(s.cx * w - half, s.cy * h - half, s.cx * w + half, s.cy * h + half)
    }

    /** Kopie der Basis mit Zeichnungen, Stickern und Texten. */
    fun withOverlays(ctx: Context, base: Bitmap, st: EditState): Bitmap {
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        val w = out.width
        val h = out.height
        for (s in st.strokes) drawStroke(c, s, w, h)
        val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        for (s in st.stickers) {
            sp.textSize = s.size * w
            c.drawText(s.emoji, s.cx * w, s.cy * h + sp.textSize * 0.35f, sp)
        }
        for (t in st.texts) TextDraw.draw(c, ctx, t, w, h)
        return out
    }

    private fun drawStroke(c: Canvas, s: Stroke, w: Int, h: Int) {
        if (s.pts.size < 4) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = s.color
            strokeWidth = max(2f, s.width * w)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val n = s.pts.size / 2
        val x0 = s.pts[0] * w
        val y0 = s.pts[1] * h
        val x1 = s.pts[(n - 1) * 2] * w
        val y1 = s.pts[(n - 1) * 2 + 1] * h
        when (s.kind) {
            0 -> {
                val path = Path()
                path.moveTo(x0, y0)
                for (i in 1 until n) path.lineTo(s.pts[i * 2] * w, s.pts[i * 2 + 1] * h)
                c.drawPath(path, p)
            }
            1 -> {
                c.drawLine(x0, y0, x1, y1, p)
                val ang = atan2((y1 - y0).toDouble(), (x1 - x0).toDouble())
                val len = max(p.strokeWidth * 4f, w * 0.03f)
                for (d in doubleArrayOf(0.5, -0.5)) {
                    val a = ang + Math.PI + d
                    c.drawLine(x1, y1, x1 + (len * cos(a)).toFloat(), y1 + (len * sin(a)).toFloat(), p)
                }
            }
            2 -> c.drawOval(RectF(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1)), p)
            else -> c.drawRect(RectF(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1)), p)
        }
    }

    /** Endergebnis in voller Qualität. maxSide = 0: Originalgröße. */
    fun finalImage(ctx: Context, src: Bitmap, st: EditState, maxSide: Int): Bitmap {
        var work = src
        if (st.brushes.isNotEmpty()) {
            work = src.copy(Bitmap.Config.ARGB_8888, true)
            BrushEngine.applyAll(work, st.brushes)
        }
        val base = base(work, st)
        if (work !== src) work.recycle()
        val full = withOverlays(ctx, base, st)
        base.recycle()
        val longest = max(full.width, full.height)
        if (maxSide <= 0 || longest <= maxSide) return full
        val k = maxSide.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(full, max(1, (full.width * k).toInt()), max(1, (full.height * k).toInt()), true)
        if (scaled !== full) full.recycle()
        return scaled
    }
}
