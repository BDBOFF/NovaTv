package java.net

import java.io.IOException

class UnknownHostException(m: String? = null) : IOException(m)
class SocketTimeoutException(m: String? = null) : IOException(m)
class ConnectException(m: String? = null) : IOException(m)

object URLEncoder {
    fun encode(s: String, enc: String): String = buildString {
        for (b in s.encodeToByteArray()) {
            val c = (b.toInt() and 0xff).toChar()
            when {
                c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-_.*" -> append(c)
                c == ' ' -> append('+')
                else -> append('%').append((b.toInt() and 0xff).toString(16).uppercase().padStart(2, '0'))
            }
        }
    }
}

object URLDecoder {
    fun decode(s: String, enc: String): String {
        val src = s.encodeToByteArray()
        val out = ByteArray(src.size)
        var n = 0
        var i = 0
        while (i < src.size) {
            when (val c = src[i].toInt().toChar()) {
                '+' -> out[n++] = 32
                '%' -> {
                    require(i + 2 < src.size) { "Encodage incomplet" }
                    out[n++] = src.decodeToString(i + 1, i + 3).toInt(16).toByte()
                    i += 2
                }
                else -> out[n++] = src[i]
            }
            i++
        }
        return out.decodeToString(0, n)
    }
}

/** Seule la partie après « ? » sert à l'appli (lien M3U collé dans l'adresse du serveur). */
class URI(private val s: String) {
    val rawQuery: String get() = s.substringAfter('?', "").substringBefore('#')
}
