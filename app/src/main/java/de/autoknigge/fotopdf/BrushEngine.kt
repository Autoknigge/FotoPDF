package de.autoknigge.fotopdf

import android.graphics.Bitmap
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Ein Pinselstrich. Punkte und Größe sind relativ zum Originalfoto, damit er in jeder Auflösung gleich wirkt. */
class Brush(val kind: Int, val color: Int, val rFrac: Float, val strength: Float) {
    val pts = ArrayList<Float>()
    var offX = 0f
    var offY = 0f
    var offSet = false
    var applied = 0
}

object BrushEngine {
    const val HEAL = 0
    const val CLONE = 1
    const val SMUDGE = 2
    const val BLUR = 3
    const val SHARP = 4
    const val COLOR = 5

    fun apply(bmp: Bitmap, b: Brush) {
        val w = bmp.width
        val h = bmp.height
        val r = max(2f, b.rFrac * min(w, h))
        val n = b.pts.size / 2
        var i = b.applied
        while (i < n) {
            val cx = b.pts[i * 2] * w
            val cy = b.pts[i * 2 + 1] * h
            if (i == 0) {
                dab(bmp, b, cx, cy, r, cx, cy)
            } else {
                val px = b.pts[(i - 1) * 2] * w
                val py = b.pts[(i - 1) * 2 + 1] * h
                val dist = hypot(cx - px, cy - py)
                val steps = max(1, (dist / (r * 0.3f)).toInt())
                for (s in 1..steps) {
                    val t = s / steps.toFloat()
                    val t0 = (s - 1) / steps.toFloat()
                    dab(bmp, b, px + (cx - px) * t, py + (cy - py) * t, r, px + (cx - px) * t0, py + (cy - py) * t0)
                }
            }
            i++
        }
        b.applied = n
    }

    fun applyAll(bmp: Bitmap, list: List<Brush>) {
        for (b in list) { b.applied = 0; apply(bmp, b) }
    }

    private fun falloff(dx: Float, dy: Float, r: Float): Float {
        val d = sqrt(dx * dx + dy * dy)
        if (d >= r) return 0f
        val t = d / r
        if (t < 0.5f) return 1f
        val u = (t - 0.5f) / 0.5f
        return 1f - u * u * (3f - 2f * u)
    }

    private fun clamp8(v: Float): Int = if (v < 0f) 0 else if (v > 255f) 255 else v.toInt()

    private fun ringMean(bmp: Bitmap, cx: Float, cy: Float, r: Float): FloatArray {
        val w = bmp.width
        val h = bmp.height
        var sr = 0f; var sg = 0f; var sb = 0f
        val n = 16
        for (k in 0 until n) {
            val a = k * (2.0 * Math.PI / n)
            val x = (cx + cos(a) * r * 1.25).roundToInt().coerceIn(0, w - 1)
            val y = (cy + sin(a) * r * 1.25).roundToInt().coerceIn(0, h - 1)
            val p = bmp.getPixel(x, y)
            sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255
        }
        return floatArrayOf(sr / n, sg / n, sb / n)
    }

    /** Liest einen Bereich; Punkte außerhalb werden auf den Rand geklemmt. */
    private fun readShifted(bmp: Bitmap, x0: Int, y0: Int, rw: Int, rh: Int, ox: Int, oy: Int): IntArray {
        val w = bmp.width
        val h = bmp.height
        val out = IntArray(rw * rh)
        val sx0 = x0 + ox
        val sy0 = y0 + oy
        if (sx0 >= 0 && sy0 >= 0 && sx0 + rw <= w && sy0 + rh <= h) {
            bmp.getPixels(out, 0, rw, sx0, sy0, rw, rh)
            return out
        }
        for (yy in 0 until rh) for (xx in 0 until rw) {
            out[yy * rw + xx] = bmp.getPixel((sx0 + xx).coerceIn(0, w - 1), (sy0 + yy).coerceIn(0, h - 1))
        }
        return out
    }

    private fun dab(bmp: Bitmap, b: Brush, cx: Float, cy: Float, r: Float, prevX: Float, prevY: Float) {
        val w = bmp.width
        val h = bmp.height
        if (b.kind == SMUDGE && prevX == cx && prevY == cy) return
        if (b.kind == HEAL && !b.offSet) chooseHealOffset(bmp, b, cx, cy, r)
        val x0 = max(0, (cx - r).toInt())
        val y0 = max(0, (cy - r).toInt())
        val x1 = min(w - 1, (cx + r).toInt() + 1)
        val y1 = min(h - 1, (cy + r).toInt() + 1)
        val rw = x1 - x0 + 1
        val rh = y1 - y0 + 1
        if (rw < 1 || rh < 1) return
        val dst = IntArray(rw * rh)
        bmp.getPixels(dst, 0, rw, x0, y0, rw, rh)
        val s = b.strength

        when (b.kind) {
            HEAL, CLONE -> {
                val ox = (b.offX * w).roundToInt()
                val oy = (b.offY * h).roundToInt()
                val src = readShifted(bmp, x0, y0, rw, rh, ox, oy)
                var cr = 0f; var cg = 0f; var cb = 0f
                if (b.kind == HEAL) {
                    val mr = ringMean(bmp, cx, cy, r)
                    val ms = ringMean(bmp, cx + ox, cy + oy, r)
                    cr = mr[0] - ms[0]; cg = mr[1] - ms[1]; cb = mr[2] - ms[2]
                }
                for (yy in 0 until rh) for (xx in 0 until rw) {
                    val a = falloff(x0 + xx - cx, y0 + yy - cy, r) * s
                    if (a <= 0f) continue
                    val i = yy * rw + xx
                    val d = dst[i]; val p = src[i]
                    val sr = clamp8(((p shr 16) and 255) + cr); val sg = clamp8(((p shr 8) and 255) + cg); val sb = clamp8((p and 255) + cb)
                    dst[i] = mix(d, sr, sg, sb, a)
                }
            }
            SMUDGE -> {
                val ox = (prevX - cx).roundToInt()
                val oy = (prevY - cy).roundToInt()
                val src = readShifted(bmp, x0, y0, rw, rh, ox, oy)
                for (yy in 0 until rh) for (xx in 0 until rw) {
                    val a = falloff(x0 + xx - cx, y0 + yy - cy, r) * s * 0.85f
                    if (a <= 0f) continue
                    val i = yy * rw + xx
                    val p = src[i]
                    dst[i] = mix(dst[i], (p shr 16) and 255, (p shr 8) and 255, p and 255, a)
                }
            }
            BLUR, SHARP -> {
                val k = max(1, (r / (if (b.kind == BLUR) 5f else 10f)).toInt())
                val ex0 = max(0, x0 - k); val ey0 = max(0, y0 - k)
                val ex1 = min(w - 1, x1 + k); val ey1 = min(h - 1, y1 + k)
                val ew = ex1 - ex0 + 1
                val eh = ey1 - ey0 + 1
                val ext = IntArray(ew * eh)
                bmp.getPixels(ext, 0, ew, ex0, ey0, ew, eh)
                val ir = IntArray((ew + 1) * (eh + 1)); val ig = IntArray((ew + 1) * (eh + 1)); val ib = IntArray((ew + 1) * (eh + 1))
                for (yy in 0 until eh) {
                    var rr = 0; var gg = 0; var bb = 0
                    for (xx in 0 until ew) {
                        val p = ext[yy * ew + xx]
                        rr += (p shr 16) and 255; gg += (p shr 8) and 255; bb += p and 255
                        val idx = (yy + 1) * (ew + 1) + xx + 1
                        val up = yy * (ew + 1) + xx + 1
                        ir[idx] = ir[up] + rr; ig[idx] = ig[up] + gg; ib[idx] = ib[up] + bb
                    }
                }
                for (yy in 0 until rh) for (xx in 0 until rw) {
                    val a = falloff(x0 + xx - cx, y0 + yy - cy, r) * s
                    if (a <= 0f) continue
                    val gx = x0 + xx - ex0
                    val gy = y0 + yy - ey0
                    val l = max(0, gx - k); val t = max(0, gy - k)
                    val rr = min(ew - 1, gx + k) + 1; val bt = min(eh - 1, gy + k) + 1
                    val cnt = (rr - l) * (bt - t)
                    val stride = ew + 1
                    val ar = (ir[bt * stride + rr] - ir[t * stride + rr] - ir[bt * stride + l] + ir[t * stride + l]) / cnt
                    val ag = (ig[bt * stride + rr] - ig[t * stride + rr] - ig[bt * stride + l] + ig[t * stride + l]) / cnt
                    val ab = (ib[bt * stride + rr] - ib[t * stride + rr] - ib[bt * stride + l] + ib[t * stride + l]) / cnt
                    val i = yy * rw + xx
                    val d = dst[i]
                    if (b.kind == BLUR) {
                        dst[i] = mix(d, ar, ag, ab, a)
                    } else {
                        val dr = (d shr 16) and 255; val dg = (d shr 8) and 255; val db = d and 255
                        val k2 = 1.6f * a
                        dst[i] = (0xFF shl 24) or (clamp8(dr + (dr - ar) * k2) shl 16) or (clamp8(dg + (dg - ag) * k2) shl 8) or clamp8(db + (db - ab) * k2)
                    }
                }
            }
            COLOR -> {
                val cr0 = (b.color shr 16) and 255
                val cg0 = (b.color shr 8) and 255
                val cb0 = b.color and 255
                val lc = max(1f, 0.299f * cr0 + 0.587f * cg0 + 0.114f * cb0)
                for (yy in 0 until rh) for (xx in 0 until rw) {
                    val a = falloff(x0 + xx - cx, y0 + yy - cy, r) * s * 0.8f
                    if (a <= 0f) continue
                    val i = yy * rw + xx
                    val d = dst[i]
                    val l = 0.299f * ((d shr 16) and 255) + 0.587f * ((d shr 8) and 255) + 0.114f * (d and 255)
                    val k = l / lc
                    dst[i] = mix(d, clamp8(cr0 * k), clamp8(cg0 * k), clamp8(cb0 * k), a)
                }
            }
        }
        bmp.setPixels(dst, 0, rw, x0, y0, rw, rh)
    }

    private fun mix(d: Int, r: Int, g: Int, bl: Int, a: Float): Int {
        val dr = (d shr 16) and 255; val dg = (d shr 8) and 255; val db = d and 255
        return (0xFF shl 24) or
            ((dr + (r - dr) * a).toInt().coerceIn(0, 255) shl 16) or
            ((dg + (g - dg) * a).toInt().coerceIn(0, 255) shl 8) or
            (db + (bl - db) * a).toInt().coerceIn(0, 255)
    }

    /** Suche einen unauffälligen Bereich in der Nähe, dessen Umgebungsfarbe zur Stelle passt. */
    private fun chooseHealOffset(bmp: Bitmap, b: Brush, cx: Float, cy: Float, r: Float) {
        val w = bmp.width
        val h = bmp.height
        val here = ringMean(bmp, cx, cy, r)
        var best = Float.MAX_VALUE
        var bx = r * 2.6f
        var by = 0f
        for (dist in floatArrayOf(2.6f, 4f)) for (k in 0 until 8) {
            val a = k * Math.PI / 4
            val ox = (cos(a) * r * dist).toFloat()
            val oy = (sin(a) * r * dist).toFloat()
            val sx = cx + ox
            val sy = cy + oy
            if (sx - r < 0 || sy - r < 0 || sx + r >= w || sy + r >= h) continue
            val m = ringMean(bmp, sx, sy, r)
            val d = abs3(m[0] - here[0], m[1] - here[1], m[2] - here[2])
            if (d < best) { best = d; bx = ox; by = oy }
        }
        b.offX = bx / w
        b.offY = by / h
        b.offSet = true
    }

    private fun abs3(a: Float, b: Float, c: Float) = kotlin.math.abs(a) + kotlin.math.abs(b) + kotlin.math.abs(c)
}
