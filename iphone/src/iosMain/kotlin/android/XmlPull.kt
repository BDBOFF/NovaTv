package org.xmlpull.v1

import java.io.IOException
import java.io.InputStream

/** Lecteur XML au fil de l'eau, suffisant pour les guides XMLTV (balises, attributs, textes, CDATA). */
class XmlPullParser {
    private lateinit var src: InputStream
    private val buf = ByteArray(1 shl 16)
    private var pos = 0
    private var end = 0
    private var acc = ByteArray(4096)
    private var pendingEnd = false
    private val attrs = HashMap<String, String>()
    private var text = ""

    var name: String? = null
        private set
    var eventType: Int = START_DOCUMENT
        private set

    fun setFeature(name: String, on: Boolean) {}
    fun setInput(input: InputStream, enc: String?) { src = input }
    fun getAttributeValue(ns: String?, key: String): String? = attrs[key]

    private fun peek(): Int {
        if (pos >= end) {
            end = maxOf(src.read(buf, 0, buf.size), 0)
            pos = 0
            if (end == 0) return -1
        }
        return buf[pos].toInt() and 0xff
    }

    private fun readUntil(stop: String): String? {
        var n = 0
        val s = stop.encodeToByteArray()
        while (true) {
            val c = peek()
            if (c < 0) return if (n == 0) null else acc.decodeToString(0, n)
            pos++
            if (n == acc.size) acc = acc.copyOf(n * 2)
            acc[n++] = c.toByte()
            if (n >= s.size && acc[n - 1] == s[s.size - 1] && s.indices.all { acc[n - s.size + it] == s[it] })
                return acc.decodeToString(0, n - s.size)
        }
    }

    fun next(): Int {
        eventType = advance()
        return eventType
    }

    private fun advance(): Int {
        if (pendingEnd) { pendingEnd = false; return END_TAG }
        val c = peek()
        if (c < 0) return END_DOCUMENT
        if (c != '<'.code) {
            text = unescape(readText())
            return TEXT
        }
        pos++
        when (peek()) {
            '?'.code -> { readUntil("?>"); return advance() }
            '!'.code -> {
                pos++
                if (peek() == '-'.code) { readUntil("-->"); return advance() }
                if (peek() == '['.code) {
                    readUntil("CDATA[")
                    text = readUntil("]]>").orEmpty()
                    return TEXT
                }
                val head = readUntil(">").orEmpty()
                if ('[' in head && ']' !in head) { readUntil("]"); readUntil(">") }
                return advance()
            }
            '/'.code -> { pos++; name = readUntil(">")?.trim(); return END_TAG }
        }
        return startTag(readTag())
    }

    private fun readText(): String {
        var n = 0
        while (true) {
            val c = peek()
            if (c < 0 || c == '<'.code) return acc.decodeToString(0, n)
            pos++
            if (n == acc.size) acc = acc.copyOf(n * 2)
            acc[n++] = c.toByte()
        }
    }

    /** Lit jusqu'au « > » de fin de balise, en ignorant ceux placés entre guillemets. */
    private fun readTag(): String {
        var n = 0
        var quote = 0
        while (true) {
            val c = peek()
            if (c < 0) throw IOException("XML incomplet")
            pos++
            if (quote == 0 && c == '>'.code) return acc.decodeToString(0, n)
            if (quote != 0) { if (c == quote) quote = 0 } else if (c == '"'.code || c == '\''.code) quote = c
            if (n == acc.size) acc = acc.copyOf(n * 2)
            acc[n++] = c.toByte()
        }
    }

    private fun startTag(raw: String): Int {
        val t = raw.trimEnd()
        val selfClosed = t.endsWith('/')
        val body = if (selfClosed) t.dropLast(1) else t
        val sp = body.indexOfFirst { it.isWhitespace() }
        name = if (sp < 0) body else body.substring(0, sp)
        attrs.clear()
        var i = if (sp < 0) body.length else sp
        while (i < body.length) {
            val eq = body.indexOf('=', i)
            if (eq < 0) break
            val key = body.substring(i, eq).trim()
            var q = eq + 1
            while (q < body.length && body[q] != '"' && body[q] != '\'') q++
            if (q >= body.length) break
            val close = body.indexOf(body[q], q + 1)
            if (close < 0) break
            attrs[key] = unescape(body.substring(q + 1, close))
            i = close + 1
        }
        pendingEnd = selfClosed
        return START_TAG
    }

    fun nextText(): String {
        val sb = StringBuilder()
        while (true) when (next()) {
            TEXT -> sb.append(text)
            END_TAG -> return sb.toString()
            else -> throw IOException("Texte attendu")
        }
    }

    private fun unescape(s: String): String {
        if ('&' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val semi = if (s[i] == '&') s.indexOf(';', i) else -1
            if (semi < 0 || semi - i > 10) { out.append(s[i++]); continue }
            val e = s.substring(i + 1, semi)
            val code = when {
                e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)
                e.startsWith("#") -> e.drop(1).toIntOrNull()
                else -> when (e) { "amp" -> 38; "lt" -> 60; "gt" -> 62; "quot" -> 34; "apos" -> 39; "nbsp" -> 160; else -> null }
            }
            if (code == null || code !in 1..0x10FFFF) { out.append(s[i++]); continue }
            if (code < 0x10000) out.append(code.toChar())
            else {
                out.append((0xD800 + ((code - 0x10000) shr 10)).toChar())
                out.append((0xDC00 + ((code - 0x10000) and 0x3ff)).toChar())
            }
            i = semi + 1
        }
        return out.toString()
    }

    companion object {
        const val FEATURE_PROCESS_NAMESPACES = "ns"
        const val START_DOCUMENT = 0
        const val END_DOCUMENT = 1
        const val START_TAG = 2
        const val END_TAG = 3
        const val TEXT = 4
    }
}
