package java.util.zip

import java.io.IOException
import java.io.InputStream
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.zlib.ZLIB_VERSION
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream

class GZIPInputStream(private val src: InputStream) : InputStream() {
    private val z = nativeHeap.alloc<z_stream>()
    private val input = ByteArray(1 shl 16)
    private var inPos = 0
    private var inEnd = 0
    private var done = false
    private var closed = false
    private val one = ByteArray(1)

    init {
        z.zalloc = null; z.zfree = null; z.opaque = null
        z.next_in = null; z.avail_in = 0u
        if (inflateInit2_(z.ptr, 15 + 16, ZLIB_VERSION, sizeOf<z_stream>().toInt()) != Z_OK) throw IOException("gzip")
    }

    override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (!done) {
            if (inPos >= inEnd) {
                inEnd = maxOf(src.read(input, 0, input.size), 0)
                inPos = 0
                if (inEnd == 0) return -1
            }
            val before = inEnd - inPos
            val produced = input.usePinned { i ->
                b.usePinned { o ->
                    z.next_in = i.addressOf(inPos).reinterpret()
                    z.avail_in = before.convert()
                    z.next_out = o.addressOf(off).reinterpret()
                    z.avail_out = len.convert()
                    val rc = inflate(z.ptr, Z_NO_FLUSH)
                    inPos += before - z.avail_in.toInt()
                    if (rc == Z_STREAM_END) done = true else if (rc != Z_OK) throw IOException("gzip $rc")
                    len - z.avail_out.toInt()
                }
            }
            if (produced > 0) return produced
        }
        return -1
    }

    override fun close() {
        if (!closed) {
            closed = true
            inflateEnd(z.ptr)
            nativeHeap.free(z)
        }
        src.close()
    }
}
