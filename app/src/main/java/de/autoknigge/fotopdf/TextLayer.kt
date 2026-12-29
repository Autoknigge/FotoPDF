package de.autoknigge.fotopdf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import kotlin.math.max

/** Schriftarten für Beschriftungen. */
object Fonts {
    val names = listOf(
        "Standard", "Schmal", "Rund", "Blase", "Graffiti", "Fein", "Schwungvoll", "Schreibschrift",
        "Handschrift", "Notiz", "Serif", "Schreibmaschine", "Kursiv", "Devonshire", "Qwigley", "Böcklin", "Sunday"
    )
    private val scale = listOf(1f, 1.1f, 1f, 1.05f, 0.9f, 1.5f, 1.2f, 0.95f, 1.4f, 1.25f, 1f, 0.9f, 1f, 1.3f, 1.5f, 1f, 1.3f)

    fun scale(i: Int): Float = scale.getOrElse(i) { 1f }

    private fun res(ctx: Context, id: Int, fallback: Typeface): Typeface =
        ResourcesCompat.getFont(ctx, id) ?: fallback

    fun face(ctx: Context, i: Int): Typeface = when (i) {
        0 -> Typeface.DEFAULT_BOLD
        1 -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
        2 -> res(ctx, R.font.fredoka_one, Typeface.DEFAULT_BOLD)
        3 -> res(ctx, R.font.chewy, Typeface.DEFAULT_BOLD)
        4 -> res(ctx, R.font.permanent_marker, Typeface.DEFAULT_BOLD)
        5 -> res(ctx, R.font.great_vibes, Typeface.SERIF)
        6 -> res(ctx, R.font.dancing_script, Typeface.SERIF)
        7 -> res(ctx, R.font.pacifico, Typeface.DEFAULT_BOLD)
        8 -> res(ctx, R.font.amatic_bold, Typeface.DEFAULT)
        9 -> res(ctx, R.font.caveat, Typeface.DEFAULT)
        10 -> res(ctx, R.font.source_serif_bold, Typeface.SERIF)
        11 -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        13 -> res(ctx, R.font.devonshire, Typeface.SERIF)
        14 -> res(ctx, R.font.qwigley, Typeface.SERIF)
        15 -> res(ctx, R.font.boecklins_universe, Typeface.SERIF)
        16 -> res(ctx, R.font.sundayscript, Typeface.SERIF)
        else -> Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
    }
}

/** Ein frei verschiebbarer Text. Position und Größe sind relativ zum Bild (Größe = Anteil der Bildbreite). */
class TextLayer(
    var text: String = "",
    var cx: Float = 0.5f,
    var cy: Float = 0.88f,
    var size: Float = 0.065f,
    var font: Int = 0,
    var style: Int = 0
)

object TextDraw {
    val styleNames = listOf("Weiß auf Schwarz", "Schwarz auf Weiß", "Weiß", "Schwarz")

    private const val BLACK = 0xFF111111.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    private class Built(val sl: StaticLayout, val box: RectF, val originX: Float, val originY: Float, val tp: TextPaint, val pad: Float)

    private fun build(ctx: Context, t: TextLayer, w: Int, h: Int): Built? {
        val s = t.text.trim()
        if (s.isEmpty()) return null
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = max(6f, w * t.size * Fonts.scale(t.font))
            typeface = Fonts.face(ctx, t.font)
            when (t.style) {
                0, 2 -> color = WHITE
                else -> color = BLACK
            }
        }
        val maxW = max(10, (w * 0.9f).toInt())
        val sl = StaticLayout.Builder.obtain(s, 0, s.length, tp, maxW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        var tw = 0f
        for (i in 0 until sl.lineCount) tw = max(tw, sl.getLineWidth(i))
        val pad = tp.textSize * 0.35f
        val cxp = t.cx * w
        val cyp = t.cy * h
        val box = RectF(cxp - tw / 2f - pad, cyp - sl.height / 2f - pad, cxp + tw / 2f + pad, cyp + sl.height / 2f + pad)
        return Built(sl, box, cxp - maxW / 2f, cyp - sl.height / 2f, tp, pad)
    }

    /** Rahmen des Textes in Bildpixeln (null, wenn leer). */
    fun measure(ctx: Context, t: TextLayer, w: Int, h: Int): RectF? = build(ctx, t, w, h)?.box

    fun draw(c: Canvas, ctx: Context, t: TextLayer, w: Int, h: Int): RectF? {
        val b = build(ctx, t, w, h) ?: return null
        if (t.style == 0 || t.style == 1) {
            val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (t.style == 0) 0xEE000000.toInt() else 0xEEFFFFFF.toInt() }
            c.drawRoundRect(b.box, b.pad, b.pad, plate)
        } else {
            b.tp.setShadowLayer(
                w * 0.005f, 0f, 0f,
                if (t.style == 2) 0xCC000000.toInt() else 0xCCFFFFFF.toInt()
            )
        }
        c.save()
        c.translate(b.originX, b.originY)
        b.sl.draw(c)
        c.restore()
        return b.box
    }
}
