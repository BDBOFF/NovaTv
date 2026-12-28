package java.security

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_SHA1
import platform.CoreCrypto.CC_SHA256

class MessageDigest private constructor(private val algo: String) {
    fun digest(data: ByteArray): ByteArray {
        val out = ByteArray(if (algo == "SHA-1") 20 else 32)
        val src = if (data.isEmpty()) ByteArray(1) else data
        src.usePinned { i ->
            out.usePinned { o ->
                if (algo == "SHA-1") CC_SHA1(i.addressOf(0), data.size.convert(), o.addressOf(0).reinterpret())
                else CC_SHA256(i.addressOf(0), data.size.convert(), o.addressOf(0).reinterpret())
            }
        }
        return out
    }
    companion object {
        fun getInstance(algo: String): MessageDigest {
            require(algo == "SHA-1" || algo == "SHA-256")
            return MessageDigest(algo)
        }
    }
}
