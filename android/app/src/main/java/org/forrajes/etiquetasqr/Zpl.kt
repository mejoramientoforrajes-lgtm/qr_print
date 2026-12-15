package org.forrajes.etiquetasqr

import kotlin.math.floor
import kotlin.math.roundToInt

data class LabelOptions(
    val widthMm: Double = 72.0,
    val heightMm: Double = 50.0,
    val marginMm: Double = 2.0,
    val font: Int = 26,
    val copies: Int = 1,
    val continuous: Boolean = false,
)

object Zpl {
    // QR byte capacity, error correction M, versions 1..40
    private val QR_CAP_M = intArrayOf(
        14, 26, 42, 62, 84, 106, 122, 152, 180, 213, 251, 287, 331, 362, 412, 450, 504, 560, 624, 666,
        711, 779, 857, 911, 997, 1059, 1125, 1190, 1264, 1370, 1452, 1538, 1628, 1722, 1809, 1911, 1989, 2099, 2213, 2331
    )

    private fun qrModules(byteLen: Int): Int? {
        val v = QR_CAP_M.indexOfFirst { it >= byteLen }
        return if (v < 0) null else 17 + 4 * (v + 1)
    }

    /** Escape for ^FH_ (hex indicator "_"). forFB also handles ^FB line breaks and backslashes. */
    fun escape(input: String, forFB: Boolean): String {
        val s = input.replace("\r\n", "\n").replace("\r", "\n")
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val ch = String(Character.toChars(cp))
            i += Character.charCount(cp)
            if (forFB && cp == '\n'.code) { sb.append("\\&"); continue }
            if (forFB && cp == '\\'.code) { sb.append("\\\\"); continue }
            if (cp in 0x20..0x7e && ch != "^" && ch != "~" && ch != "_") {
                sb.append(ch)
            } else {
                for (b in ch.toByteArray(Charsets.UTF_8)) {
                    sb.append('_').append(String.format("%02X", b.toInt() and 0xff))
                }
            }
        }
        return sb.toString()
    }

    fun build(data: String, o: LabelOptions): String {
        val dpmm = 8.0 // 203 dpi
        val pw = (o.widthMm * dpmm).roundToInt()
        val ll = (o.heightMm * dpmm).roundToInt()
        val m = (o.marginMm * dpmm).roundToInt()
        val font = o.font
        val byteLen = data.toByteArray(Charsets.UTF_8).size
        val modules = qrModules(byteLen)
            ?: throw IllegalArgumentException("El contenido es demasiado largo para un QR ($byteLen bytes).")

        var mag = floor(minOf((ll - 2 * m).toDouble(), pw * 0.55) / modules).toInt()
        mag = mag.coerceIn(1, 10)
        val qrSize = modules * mag

        var tx = m + qrSize + m
        var ty = m
        var tw = pw - tx - m
        if (tw < 150) { tx = m; ty = m + qrSize + m; tw = pw - 2 * m } // text below the QR
        val lineH = font + 4
        val maxLines = maxOf(1, (ll - ty - m) / lineH)

        val z = mutableListOf(
            "^XA", "^CI28", if (o.continuous) "^MNN" else "^MNY", "^PW$pw", "^LL$ll", "^LH0,0",
            "^FO$m,$m^BQN,2,$mag^FH_^FDMA,${escape(data, false)}^FS"
        )
        if (ty + lineH <= ll) {
            z += "^FO$tx,$ty^A0N,$font,$font^FB$tw,$maxLines,4,L,0^FH_^FD${escape(data, true)}^FS"
        }
        z += "^PQ${o.copies}"
        z += "^XZ"
        return z.joinToString("\n") + "\n"
    }
}
