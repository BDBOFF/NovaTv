package compat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

/**
 * Un gros catalogue (100 000 films) décodé d'un bloc occupe plus d'un Go : iOS ferme alors l'appli.
 * Ici chaque élément de la liste n'est décodé qu'au moment où il est lu, puis aussitôt libéré.
 */
fun parseLazy(json: Json, text: String): JsonElement {
    if (text.length < 200_000 || text[0] != '[') return json.parseToJsonElement(text)
    val bounds = splitArray(text) ?: return json.parseToJsonElement(text)
    return JsonArray(object : AbstractList<JsonElement>() {
        override val size = bounds.size / 2
        override fun get(index: Int) = json.parseToJsonElement(text.substring(bounds[2 * index], bounds[2 * index + 1]))
    })
}

/** Positions (début, fin) des éléments du tableau, ou null si le texte n'est pas un tableau complet. */
private fun splitArray(t: String): IntArray? {
    var out = IntArray(4096)
    var n = 0
    var depth = 0
    var inString = false
    var start = 1
    var i = 0
    var end = -1
    fun add(from: Int, to: Int) {
        if (n + 2 > out.size) out = out.copyOf(out.size * 2)
        out[n++] = from; out[n++] = to
    }
    while (i < t.length) {
        val c = t[i]
        if (inString) {
            if (c == '\\') i++ else if (c == '"') inString = false
        } else when (c) {
            '"' -> inString = true
            '[', '{' -> depth++
            ']', '}' -> if (--depth == 0) { end = i; break }
            ',' -> if (depth == 1) { add(start, i); start = i + 1 }
        }
        i++
    }
    if (end < 0) return null
    for (k in end + 1 until t.length) if (!t[k].isWhitespace()) return null
    if (n > 0 || t.substring(start, end).isNotBlank()) add(start, end)
    return out.copyOf(n)
}
