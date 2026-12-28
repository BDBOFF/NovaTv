package java.io

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.Foundation.timeIntervalSince1970
import platform.posix.FILE
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.rename

open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)
class EOFException : IOException("Fin de fichier inattendue")

interface Closeable : AutoCloseable

abstract class InputStream : Closeable {
    abstract fun read(): Int
    fun read(b: ByteArray): Int = read(b, 0, b.size)
    open fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var n = 0
        while (n < len) {
            val c = read()
            if (c < 0) break
            b[off + n++] = c.toByte()
        }
        return if (n == 0) -1 else n
    }
    open fun mark(limit: Int) {}
    open fun reset() { throw IOException("reset impossible") }
    override fun close() {}
}

abstract class OutputStream : Closeable {
    abstract fun write(b: ByteArray, off: Int, len: Int)
    fun write(b: ByteArray) = write(b, 0, b.size)
    open fun flush() {}
    override fun close() {}
}

class ByteArrayInputStream(private val data: ByteArray) : InputStream() {
    private var pos = 0
    private var marked = 0
    override fun read(): Int = if (pos < data.size) data[pos++].toInt() and 0xff else -1
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val n = minOf(len, data.size - pos)
        if (n <= 0) return -1
        data.copyInto(b, off, pos, pos + n)
        pos += n
        return n
    }
    override fun mark(limit: Int) { marked = pos }
    override fun reset() { pos = marked }
}

private class FileInputStream(path: String) : InputStream() {
    private var fp: CPointer<FILE>? = fopen(path, "rb") ?: throw IOException("Fichier illisible")
    private val one = ByteArray(1)
    override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val f = fp ?: throw IOException("Fichier fermé")
        val n = b.usePinned { fread(it.addressOf(off), 1.convert(), len.convert(), f) }.toInt()
        return if (n <= 0) -1 else n
    }
    override fun close() { fp?.let { fclose(it) }; fp = null }
}

private class FileOutputStream(path: String) : OutputStream() {
    private var fp: CPointer<FILE>? = fopen(path, "wb") ?: throw IOException("Écriture impossible")
    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len == 0) return
        val f = fp ?: throw IOException("Fichier fermé")
        val n = b.usePinned { fwrite(it.addressOf(off), 1.convert(), len.convert(), f) }.toInt()
        if (n != len) throw IOException("Stockage plein")
    }
    override fun close() {
        val f = fp ?: return
        fp = null
        if (fclose(f) != 0) throw IOException("Stockage plein")
    }
}

class BufferedInputStream(private val src: InputStream, size: Int = 8192) : InputStream() {
    private val buf = ByteArray(size)
    private var pos = 0
    private var end = 0
    private var marked = 0
    private fun fill(): Boolean {
        val n = src.read(buf, 0, buf.size)
        pos = 0; marked = 0
        end = maxOf(n, 0)
        return n > 0
    }
    override fun read(): Int = if (pos < end || fill()) buf[pos++].toInt() and 0xff else -1
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (pos >= end && !fill()) return -1
        val n = minOf(len, end - pos)
        buf.copyInto(b, off, pos, pos + n)
        pos += n
        return n
    }
    /** Utilisé seulement pour relire les 2 premiers octets d'un fichier. */
    override fun mark(limit: Int) { marked = pos }
    override fun reset() { pos = marked }
    override fun close() = src.close()
}

class BufferedOutputStream(private val out: OutputStream, size: Int = 8192) : OutputStream() {
    private val buf = ByteArray(size)
    private var n = 0
    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len > buf.size - n) drain()
        if (len > buf.size) return out.write(b, off, len)
        b.copyInto(buf, n, off, off + len)
        n += len
    }
    private fun drain() { out.write(buf, 0, n); n = 0 }
    override fun flush() { drain(); out.flush() }
    override fun close() {
        try { flush() } finally { out.close() }
    }
}

class DataInputStream(private val src: InputStream) : Closeable {
    private var tmp = ByteArray(512)
    private fun need(n: Int): ByteArray {
        if (tmp.size < n) tmp = ByteArray(n)
        var got = 0
        while (got < n) {
            val r = src.read(tmp, got, n - got)
            if (r < 0) throw EOFException()
            got += r
        }
        return tmp
    }
    private fun u(b: ByteArray, i: Int) = b[i].toInt() and 0xff
    fun readBoolean(): Boolean = need(1)[0].toInt() != 0
    fun readInt(): Int = need(4).let { (u(it, 0) shl 24) or (u(it, 1) shl 16) or (u(it, 2) shl 8) or u(it, 3) }
    fun readLong(): Long = (readInt().toLong() shl 32) or (readInt().toLong() and 0xffffffffL)
    fun readDouble(): Double = Double.fromBits(readLong())
    fun readUTF(): String {
        val n = need(2).let { (u(it, 0) shl 8) or u(it, 1) }
        return if (n == 0) "" else need(n).decodeToString(0, n)
    }
    override fun close() = src.close()
}

class DataOutputStream(private val out: OutputStream) : Closeable {
    private val b = ByteArray(8)
    fun writeBoolean(v: Boolean) { b[0] = if (v) 1 else 0; out.write(b, 0, 1) }
    fun writeInt(v: Int) { for (i in 0..3) b[i] = (v ushr (24 - 8 * i)).toByte(); out.write(b, 0, 4) }
    fun writeLong(v: Long) { for (i in 0..7) b[i] = (v ushr (56 - 8 * i)).toByte(); out.write(b, 0, 8) }
    fun writeDouble(v: Double) = writeLong(v.toRawBits())
    fun writeUTF(s: String) {
        val d = s.encodeToByteArray()
        if (d.size > 65535) throw IOException("Texte trop long")
        b[0] = (d.size ushr 8).toByte(); b[1] = d.size.toByte()
        out.write(b, 0, 2); out.write(d)
    }
    override fun close() = out.close()
}

class BufferedReader(private val src: InputStream) : Closeable {
    private var acc = ByteArray(1024)
    fun readLine(): String? {
        var n = 0
        while (true) {
            val c = src.read()
            if (c < 0) { if (n == 0) return null; break }
            if (c == 10) break
            if (n == acc.size) acc = acc.copyOf(n * 2)
            acc[n++] = c.toByte()
        }
        if (n > 0 && acc[n - 1] == 13.toByte()) n--
        return acc.decodeToString(0, n)
    }
    inline fun <T> useLines(block: (Sequence<String>) -> T): T = use { block(generateSequence { readLine() }) }
    override fun close() = src.close()
}

class File(val path: String) {
    constructor(parent: File?, child: String) : this(if (parent == null) child else parent.path.trimEnd('/') + "/" + child)
    constructor(parent: String, child: String) : this(File(parent), child)

    private val fm get() = NSFileManager.defaultManager
    val name: String get() = path.substringAfterLast('/')
    val parentFile: File? get() = path.substringBeforeLast('/', "").takeIf { it.isNotEmpty() }?.let { File(it) }
    val absolutePath: String get() = path

    private fun attr(key: String?): Any? = fm.attributesOfItemAtPath(path, null)?.get(key)
    fun exists(): Boolean = fm.fileExistsAtPath(path)
    /** iOS rend ce nombre tantôt en NSNumber, tantôt déjà converti en nombre Kotlin. */
    fun length(): Long = when (val v = attr(NSFileSize)) {
        is NSNumber -> v.longLongValue
        is Number -> v.toLong()
        else -> 0L
    }
    fun lastModified(): Long = ((attr(NSFileModificationDate) as? NSDate)?.timeIntervalSince1970 ?: 0.0).times(1000).toLong()
    fun mkdirs(): Boolean = fm.createDirectoryAtPath(path, true, null, null)
    fun delete(): Boolean = fm.removeItemAtPath(path, null)
    fun deleteRecursively(): Boolean = !exists() || delete()
    fun renameTo(to: File): Boolean = rename(path, to.path) == 0
    fun resolve(child: String): File = File(this, child)
    fun listFiles(): Array<File>? =
        fm.contentsOfDirectoryAtPath(path, null)?.map { File(this, it as String) }?.toTypedArray()

    fun inputStream(): InputStream = FileInputStream(path)
    fun outputStream(): OutputStream = FileOutputStream(path)
    fun bufferedReader(): BufferedReader = BufferedReader(BufferedInputStream(inputStream(), 1 shl 16))
    fun readText(): String {
        val size = length().toInt()
        val out = ByteArray(size)
        var got = 0
        inputStream().use { s ->
            while (got < size) {
                val n = s.read(out, got, size - got)
                if (n < 0) break
                got += n
            }
        }
        return out.decodeToString(0, got)
    }
    /** Passe par un fichier temporaire : une coupure ne laisse jamais un fichier à moitié écrit. */
    fun writeText(text: String) {
        val tmp = File("$path.part")
        tmp.outputStream().use { it.write(text.encodeToByteArray()) }
        if (!tmp.renameTo(this)) throw IOException("Écriture impossible")
    }
    override fun toString() = path
}
