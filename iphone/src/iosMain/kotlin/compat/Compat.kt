@file:Suppress("FunctionName", "NOTHING_TO_INLINE")

package compat

import java.io.InputStream
import java.io.OutputStream
import platform.Foundation.NSDate
import platform.Foundation.NSRecursiveLock
import platform.Foundation.timeIntervalSince1970
import kotlin.native.identityHashCode

/** Petits équivalents de ce que la JVM met d'office à disposition du code Android. */
object System {
    fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()
    fun identityHashCode(o: Any?): Int = o?.identityHashCode() ?: 0
}

object Charsets {
    val UTF_8 = "UTF-8"
}

fun String.toByteArray(charset: String = Charsets.UTF_8): ByteArray = encodeToByteArray()
fun String(bytes: ByteArray, charset: String = Charsets.UTF_8): String = bytes.decodeToString()

private val locks = Array(64) { NSRecursiveLock() }

@PublishedApi
internal fun lockFor(o: Any): NSRecursiveLock = locks[(o.identityHashCode() and 0x7fffffff) % locks.size]

inline fun <R> synchronized(lock: Any, block: () -> R): R {
    val l = lockFor(lock)
    l.lock()
    try {
        return block()
    } finally {
        l.unlock()
    }
}

fun <K : Comparable<K>, V> Map<K, V>.toSortedMap(): Map<K, V> {
    val out = LinkedHashMap<K, V>()
    keys.sorted().forEach { k -> @Suppress("UNCHECKED_CAST") out.put(k, this[k] as V) }
    return out
}

/** Table toujours triée par clé (les saisons d'une série) : très peu d'éléments, on retrie à la lecture. */
class SortedMap<K : Comparable<K>, V>(private val m: LinkedHashMap<K, V> = LinkedHashMap()) : MutableMap<K, V> by m {
    private fun sorted(): LinkedHashMap<K, V> = LinkedHashMap<K, V>().also { o -> m.entries.sortedBy { it.key }.forEach { o[it.key] = it.value } }
    override val entries get() = sorted().entries
    override val keys get() = sorted().keys
    override val values get() = sorted().values
}

fun <K : Comparable<K>, V> sortedMapOf(): MutableMap<K, V> = SortedMap()

fun InputStream.copyTo(out: OutputStream, bufferSize: Int = 8192): Long {
    val buf = ByteArray(bufferSize)
    var total = 0L
    while (true) {
        val n = read(buf, 0, buf.size)
        if (n < 0) return total
        out.write(buf, 0, n)
        total += n
    }
}

/** Répétition de touche : n'existe que sur la télécommande Android. */
val Any.repeatCount: Int get() = 0

private val formatRx = kotlin.text.Regex("%(0)?(\\d+)?(?:\\.(\\d+))?([dsfx%])")

/** Sous-ensemble de String.format utilisé par l'appli (%d, %02d, %02x, %s, %.1f), virgule décimale française. */
fun String.format(vararg args: Any?): String {
    var i = 0
    return formatRx.replace(this) { m ->
        val type = m.groupValues[4]
        if (type == "%") return@replace "%"
        val arg = args.getOrNull(i++)
        val width = m.groupValues[2].toIntOrNull() ?: 0
        val body = when (type) {
            "x" -> when (arg) {
                is Byte -> (arg.toInt() and 0xff).toString(16)
                is Int -> arg.toUInt().toString(16)
                is Long -> arg.toULong().toString(16)
                else -> arg.toString()
            }
            "f" -> fixed((arg as Number).toDouble(), m.groupValues[3].toIntOrNull() ?: 6)
            else -> arg.toString()
        }
        body.padStart(width, if (m.groupValues[1] == "0") '0' else ' ')
    }
}

private fun fixed(v: Double, decimals: Int): String {
    var pow = 1L
    repeat(decimals) { pow *= 10 }
    val scaled = kotlin.math.floor(kotlin.math.abs(v) * pow + 0.5).toLong()
    val sign = if (v < 0 && scaled != 0L) "-" else ""
    if (decimals == 0) return "$sign$scaled"
    return "$sign${scaled / pow},${(scaled % pow).toString().padStart(decimals, '0')}"
}
