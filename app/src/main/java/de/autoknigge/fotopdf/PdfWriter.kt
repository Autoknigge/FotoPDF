package de.autoknigge.fotopdf

import java.io.OutputStream
import java.util.Locale

/**
 * Minimaler PDF-Schreiber: jede Seite enthält genau ein JPEG-Bild (DCTDecode).
 * Dadurch bleiben PDFs klein, und es werden bewusst keine Metadaten (Info-Dictionary) geschrieben.
 */
class PdfWriter(private val out: OutputStream) {

    private var pos = 0L
    private val offsets = HashMap<Int, Long>()
    private val pageIds = ArrayList<Int>()
    private var nextId = 4 // 1 = Catalog, 2 = Pages, 3 = Schrift (Helvetica)

    val pageCount: Int get() = pageIds.size

    init {
        write("%PDF-1.4\n")
        write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))
    }

    private fun write(s: String) = write(s.toByteArray(Charsets.ISO_8859_1))

    private fun write(b: ByteArray) {
        out.write(b)
        pos += b.size
    }

    private fun f(v: Float): String = String.format(Locale.US, "%.2f", v)

    /**
     * @param pageW,pageH Seitengröße in PDF-Punkten
     * @param x,y,w,h     Position/Größe des Bildes auf der Seite (Ursprung unten links)
     */
    fun addPage(
        jpeg: ByteArray, imgW: Int, imgH: Int,
        pageW: Float, pageH: Float,
        x: Float, y: Float, w: Float, h: Float,
        caption: String? = null, captionY: Float = 12f, captionSize: Float = 9f
    ) {
        val imgId = nextId++
        val contId = nextId++
        val pageId = nextId++

        offsets[imgId] = pos
        write("$imgId 0 obj\n<< /Type /XObject /Subtype /Image /Width $imgW /Height $imgH " +
            "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n")
        write(jpeg)
        write("\nendstream\nendobj\n")

        var content = "q ${f(w)} 0 0 ${f(h)} ${f(x)} ${f(y)} cm /Im0 Do Q\n"
        if (!caption.isNullOrEmpty()) {
            val tx = ((pageW - textWidth(caption, captionSize)) / 2f).coerceAtLeast(6f)
            content += "BT /F1 ${f(captionSize)} Tf 0.25 0.25 0.25 rg ${f(tx)} ${f(captionY)} Td (${escape(caption)}) Tj ET\n"
        }
        val contentBytes = content.toByteArray(Charsets.ISO_8859_1)
        offsets[contId] = pos
        write("$contId 0 obj\n<< /Length ${contentBytes.size} >>\nstream\n")
        write(contentBytes)
        write("endstream\nendobj\n")

        offsets[pageId] = pos
        write("$pageId 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${f(pageW)} ${f(pageH)}] " +
            "/Resources << /XObject << /Im0 $imgId 0 R >> /Font << /F1 3 0 R >> >> /Contents $contId 0 R >>\nendobj\n")
        pageIds.add(pageId)
    }

    /** Breite eines Textes in Helvetica (Punkt); Zeichen außerhalb von ASCII zählen als mittelbreit. */
    private fun textWidth(t: String, size: Float): Float {
        var sum = 0
        for (ch in t) sum += if (ch.code in 32..126) HELV[ch.code - 32] else 556
        return sum * size / 1000f
    }

    /** Text für eine PDF-Zeichenkette (WinAnsi): Klammern und Rückstrich maskieren, Unbekanntes wird „?“. */
    private fun escape(t: String): String {
        val sb = StringBuilder()
        for (ch in t) {
            when {
                ch == '(' || ch == ')' || ch == '\\' -> sb.append('\\').append(ch)
                ch.code in 32..126 || ch.code in 160..255 -> sb.append(ch)
                else -> sb.append('?')
            }
        }
        return sb.toString()
    }

    fun finish() {
        offsets[3] = pos
        write("3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>\nendobj\n")
        offsets[2] = pos
        val kids = pageIds.joinToString(" ") { "$it 0 R" }
        write("2 0 obj\n<< /Type /Pages /Kids [$kids] /Count ${pageIds.size} >>\nendobj\n")

        offsets[1] = pos
        write("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        val xrefPos = pos
        val sb = StringBuilder()
        sb.append("xref\n0 $nextId\n")
        sb.append("0000000000 65535 f \n")
        for (id in 1 until nextId) {
            sb.append(String.format(Locale.US, "%010d 00000 n \n", offsets[id] ?: 0L))
        }
        sb.append("trailer\n<< /Size $nextId /Root 1 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        write(sb.toString())
        out.flush()
    }

    private companion object {
        /** Helvetica-Breiten (1/1000 em) für die Zeichen 32 bis 126. */
        val HELV = intArrayOf(
            278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
            1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
            333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,
            556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584
        )
    }
}
