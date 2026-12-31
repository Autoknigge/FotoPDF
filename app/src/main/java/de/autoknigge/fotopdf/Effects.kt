package de.autoknigge.fotopdf

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Bildeffekte auf dem fertig gedrehten und eingefärbten Foto. */
object Effects {

    val duoNames = listOf("Aus", "Gold", "Blau", "Rosa", "Grün", "Rot")
    private val duoDark = intArrayOf(0, 0x2B1B05, 0x0A1A3A, 0x3A0F2C, 0x0B2A1C, 0x2A0808)
    private val duoLight = intArrayOf(0, 0xFFE9A8, 0xBFE0FF, 0xFFD3EA, 0xD3F5C6, 0xFFD0B8)

    fun any(st: EditState) = st.filter >= EditRender.PIXEL_FILTER_FROM || st.vignette > 0 || st.grain > 0 || st.vintage > 0 || st.glow > 0 || st.tilt > 0 || st.duo > 0

    fun apply(bmp: Bitmap, st: EditState) {
        if (!any(st)) return
        val w = bmp.width
        val h = bmp.height
        var px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)

        if (st.filter >= EditRender.PIXEL_FILTER_FROM) px = pixelFilter(px, w, h, st.filter)
        if (st.tilt > 0) px = tilt(px, w, h, st)
        if (st.glow > 0) glow(px, w, h, st.glow / 100f)

        val vin = st.vignette / 100f
        val grain = st.grain / 100f * 28f
        val vint = st.vintage / 100f
        val duo = st.duo
        val rnd = java.util.Random(7)
        val cx = w / 2f
        val cy = h / 2f
        val maxD = sqrt(cx * cx + cy * cy)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val p = px[i]
                var r = ((p shr 16) and 255).toFloat()
                var g = ((p shr 8) and 255).toFloat()
                var b = (p and 255).toFloat()
                if (vint > 0f) {
                    r = r * (1f - 0.16f * vint) + 40f * vint
                    g = g * (1f - 0.16f * vint) + 34f * vint
                    b = b * (1f - 0.16f * vint) + 26f * vint
                    r *= 1f + 0.07f * vint
                    b *= 1f - 0.1f * vint
                }
                if (duo > 0) {
                    val l = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                    val d = duoDark[duo]; val lt = duoLight[duo]
                    r = ((d shr 16) and 255) + (((lt shr 16) and 255) - ((d shr 16) and 255)) * l
                    g = ((d shr 8) and 255) + (((lt shr 8) and 255) - ((d shr 8) and 255)) * l
                    b = (d and 255) + ((lt and 255) - (d and 255)) * l
                }
                var v = vin
                if (vint > 0f) v = max(v, 0.35f * vint)
                if (v > 0f) {
                    val dx = x - cx; val dy = y - cy
                    val t = (sqrt(dx * dx + dy * dy) / maxD - 0.35f) / 0.65f
                    if (t > 0f) {
                        val k = 1f - v * min(1f, t * t * 1.4f)
                        r *= k; g *= k; b *= k
                    }
                }
                if (grain > 0f) {
                    val n = (rnd.nextFloat() - 0.5f) * 2f * grain
                    r += n; g += n; b += n
                }
                px[i] = (0xFF shl 24) or (c8(r) shl 16) or (c8(g) shl 8) or c8(b)
            }
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
    }

    private fun lum(p: Int): Float = 0.299f * ((p shr 16) and 255) + 0.587f * ((p shr 8) and 255) + 0.114f * (p and 255)

    private fun gray(v: Float): Int { val c = c8(v); return (0xFF shl 24) or (c shl 16) or (c shl 8) or c }

    private fun pixelFilter(px: IntArray, w: Int, h: Int, f: Int): IntArray {
        val out = IntArray(px.size)
        when (f) {
            17 -> { // Blau-Gelb
                for (i in px.indices) {
                    val l = lum(px[i]) / 255f
                    val r = 16 + (255 - 16) * l
                    val g = 38 + (222 - 38) * l
                    val b = 110 + (110 - 110) * l + 30f * (1f - kotlin.math.abs(2f * l - 1f))
                    val p = px[i]
                    out[i] = (0xFF shl 24) or
                        (c8(r * 0.88f + ((p shr 16) and 255) * 0.12f) shl 16) or
                        (c8(g * 0.88f + ((p shr 8) and 255) * 0.12f) shl 8) or
                        c8(b * 0.88f + (p and 255) * 0.12f)
                }
            }
            18 -> { // Comic: Farbstufen + Kanten
                val gr = FloatArray(px.size) { lum(px[it]) }
                for (y in 0 until h) for (x in 0 until w) {
                    val i = y * w + x
                    val p = px[i]
                    var r = ((p shr 16) and 255) / 255f
                    var g = ((p shr 8) and 255) / 255f
                    var b = (p and 255) / 255f
                    r = Math.round(r * 4f) / 4f; g = Math.round(g * 4f) / 4f; b = Math.round(b * 4f) / 4f
                    var edge = 0f
                    if (x > 0 && y > 0 && x < w - 1 && y < h - 1) {
                        val gx = gr[i + 1] - gr[i - 1] + 0.5f * (gr[i + w + 1] - gr[i + w - 1] + gr[i - w + 1] - gr[i - w - 1])
                        val gy = gr[i + w] - gr[i - w] + 0.5f * (gr[i + w + 1] - gr[i - w + 1] + gr[i + w - 1] - gr[i - w - 1])
                        edge = sqrt(gx * gx + gy * gy)
                    }
                    val k = if (edge > 70f) 0.1f else 1f
                    out[i] = (0xFF shl 24) or (c8(r * 255f * k * 1.08f) shl 16) or (c8(g * 255f * k * 1.08f) shl 8) or c8(b * 255f * k * 1.08f)
                }
            }
            19 -> { // Skizze
                val inv = IntArray(px.size) { val c = 255 - c8(lum(px[it])); (0xFF shl 24) or (c shl 16) or (c shl 8) or c }
                val bl = boxBlur(boxBlur(inv, w, h, max(2, w / 150)), w, h, max(2, w / 150))
                for (i in px.indices) {
                    val g = lum(px[i])
                    val b = (bl[i] and 255).toFloat()
                    out[i] = gray(min(255f, g * 255f / max(1f, 255f - b)))
                }
            }
            20 -> { // Relief
                for (y in 0 until h) for (x in 0 until w) {
                    val i = y * w + x
                    val a = px[(max(y - 1, 0)) * w + max(x - 1, 0)]
                    val c = px[(min(y + 1, h - 1)) * w + min(x + 1, w - 1)]
                    val p = px[i]
                    val r = 128f + (((a shr 16) and 255) - ((c shr 16) and 255)) * 1.3f
                    val g = 128f + (((a shr 8) and 255) - ((c shr 8) and 255)) * 1.3f
                    val b = 128f + ((a and 255) - (c and 255)) * 1.3f
                    out[i] = (0xFF shl 24) or
                        (c8(r * 0.7f + ((p shr 16) and 255) * 0.3f) shl 16) or
                        (c8(g * 0.7f + ((p shr 8) and 255) * 0.3f) shl 8) or
                        c8(b * 0.7f + (p and 255) * 0.3f)
                }
            }
            else -> { // 3D Rot-Cyan
                val sh = max(2, w / 70)
                for (y in 0 until h) for (x in 0 until w) {
                    val l = px[y * w + max(x - sh, 0)]
                    val r = px[y * w + min(x + sh, w - 1)]
                    out[y * w + x] = (0xFF shl 24) or (l and 0x00FF0000) or (r and 0x0000FFFF)
                }
            }
        }
        return out
    }

    private fun c8(v: Float): Int = if (v < 0f) 0 else if (v > 255f) 255 else v.toInt()

    private fun tilt(px: IntArray, w: Int, h: Int, st: EditState): IntArray {
        val r = max(2, (st.tilt / 100f * w / 45f).toInt())
        val blurred = boxBlur(boxBlur(px, w, h, r), w, h, r)
        val fy = st.tiltPos / 100f
        val hw = st.tiltWidth / 200f
        for (y in 0 until h) {
            val d = abs(y / h.toFloat() - fy)
            val t = ((d - hw) / 0.25f).coerceIn(0f, 1f)
            val a = t * t * (3f - 2f * t)
            if (a <= 0f) continue
            for (x in 0 until w) {
                val i = y * w + x
                val p = px[i]; val q = blurred[i]
                val rr = ((p shr 16) and 255) + ((((q shr 16) and 255) - ((p shr 16) and 255)) * a).toInt()
                val gg = ((p shr 8) and 255) + ((((q shr 8) and 255) - ((p shr 8) and 255)) * a).toInt()
                val bb = (p and 255) + (((q and 255) - (p and 255)) * a).toInt()
                px[i] = (0xFF shl 24) or (rr.coerceIn(0, 255) shl 16) or (gg.coerceIn(0, 255) shl 8) or bb.coerceIn(0, 255)
            }
        }
        return px
    }

    private fun glow(px: IntArray, w: Int, h: Int, amt: Float) {
        val bright = IntArray(px.size)
        for (i in px.indices) {
            val p = px[i]
            val r = (p shr 16) and 255; val g = (p shr 8) and 255; val b = p and 255
            val l = 0.299f * r + 0.587f * g + 0.114f * b
            val k = ((l - 150f) / 105f).coerceIn(0f, 1f)
            bright[i] = (0xFF shl 24) or ((r * k).toInt() shl 16) or ((g * k).toInt() shl 8) or (b * k).toInt()
        }
        val rad = max(3, w / 40)
        val bl = boxBlur(boxBlur(bright, w, h, rad), w, h, rad)
        for (i in px.indices) {
            val p = px[i]; val q = bl[i]
            val r = 255 - (255 - ((p shr 16) and 255)) * (255 - (((q shr 16) and 255) * amt * 1.4f).coerceAtMost(255f)) / 255f
            val g = 255 - (255 - ((p shr 8) and 255)) * (255 - (((q shr 8) and 255) * amt * 1.4f).coerceAtMost(255f)) / 255f
            val b = 255 - (255 - (p and 255)) * (255 - ((q and 255) * amt * 1.4f).coerceAtMost(255f)) / 255f
            px[i] = (0xFF shl 24) or (c8(r) shl 16) or (c8(g) shl 8) or c8(b)
        }
    }

    fun boxBlur(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        val tmp = IntArray(w * h)
        val out = IntArray(w * h)
        val div = 2 * r + 1
        for (y in 0 until h) {
            val row = y * w
            var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) {
                val p = src[row + i.coerceIn(0, w - 1)]
                sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255
            }
            for (x in 0 until w) {
                tmp[row + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val a = src[row + min(x + r + 1, w - 1)]
                val s = src[row + max(x - r, 0)]
                sr += ((a shr 16) and 255) - ((s shr 16) and 255)
                sg += ((a shr 8) and 255) - ((s shr 8) and 255)
                sb += (a and 255) - (s and 255)
            }
        }
        for (x in 0 until w) {
            var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) {
                val p = tmp[i.coerceIn(0, h - 1) * w + x]
                sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255
            }
            for (y in 0 until h) {
                out[y * w + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val a = tmp[min(y + r + 1, h - 1) * w + x]
                val s = tmp[max(y - r, 0) * w + x]
                sr += ((a shr 16) and 255) - ((s shr 16) and 255)
                sg += ((a shr 8) and 255) - ((s shr 8) and 255)
                sb += (a and 255) - (s and 255)
            }
        }
        return out
    }
}
