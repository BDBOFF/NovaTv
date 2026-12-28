package okhttp3

import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.usePinned
import platform.Foundation.HTTPBody
import platform.Foundation.HTTPMethod
import platform.Foundation.NSCharacterSet
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableCharacterSet
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.URLQueryAllowedCharacterSet
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.Foundation.stringByAddingPercentEncodingWithAllowedCharacters
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.posix.memcpy

/** Mêmes appels qu'OkHttp côté Android, exécutés par le réseau natif de l'iPhone (NSURLSession). */
class MediaType internal constructor(val value: String) {
    companion object {
        fun String.toMediaType() = MediaType(this)
    }
}

class RequestBody internal constructor(internal val bytes: ByteArray, internal val type: MediaType?) {
    companion object {
        fun String.toRequestBody(contentType: MediaType? = null) = RequestBody(encodeToByteArray(), contentType)
    }
}

class Request internal constructor(
    internal val url: String,
    internal val method: String,
    internal val headers: Map<String, String>,
    internal val body: RequestBody?,
) {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
    fun newBuilder() = Builder().also { b -> b.url(url); b.method = method; b.body = body; b.headers.putAll(headers) }

    class Builder {
        private var url = ""
        internal var method = "GET"
        internal var body: RequestBody? = null
        internal val headers = LinkedHashMap<String, String>()
        fun url(u: String) = apply { url = u }
        fun header(k: String, v: String) = apply { headers.keys.firstOrNull { it.equals(k, true) }?.let { headers.remove(it) }; headers[k] = v }
        fun get() = apply { method = "GET"; body = null }
        fun post(b: RequestBody) = apply { method = "POST"; body = b }
        fun patch(b: RequestBody) = apply { method = "PATCH"; body = b }
        fun build() = Request(url, method, headers.toMap(), body)
    }
}

class ResponseBody internal constructor(private val data: NSData) {
    private fun bytes(): ByteArray {
        val n = data.length.toInt()
        val out = ByteArray(n)
        if (n > 0) out.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        return out
    }
    fun string(): String = bytes().decodeToString()
    fun byteStream(): InputStream = ByteArrayInputStream(bytes())
    fun contentLength(): Long = data.length.toLong()
}

class Response internal constructor(val code: Int, val body: ResponseBody?) : Closeable {
    val isSuccessful: Boolean get() = code in 200..299
    override fun close() {}
}

fun interface Interceptor {
    fun intercept(chain: Chain): Response
    interface Chain {
        fun request(): Request
        fun proceed(request: Request): Response
    }
}

class Call internal constructor(private val client: OkHttpClient, private val request: Request) {
    fun execute(): Response = run(0, request)
    private fun run(i: Int, r: Request): Response {
        val next = client.interceptors.getOrNull(i) ?: return client.send(r)
        return next.intercept(object : Interceptor.Chain {
            override fun request() = r
            override fun proceed(request: Request) = run(i + 1, request)
        })
    }
}

class OkHttpClient private constructor(b: Builder) {
    internal val interceptors = b.interceptors.toList()
    private val session = NSURLSession.sessionWithConfiguration(
        NSURLSessionConfiguration.defaultSessionConfiguration.apply {
            timeoutIntervalForRequest = b.readTimeout
            requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData
            URLCache = null
        }
    )

    fun newCall(r: Request) = Call(this, r)

    internal fun send(r: Request): Response {
        val req = NSMutableURLRequest(uRL = toUrl(r.url))
        req.setHTTPMethod(r.method)
        r.headers.forEach { (k, v) -> req.setValue(v, forHTTPHeaderField = k) }
        r.body?.let { b ->
            b.type?.let { req.setValue(it.value, forHTTPHeaderField = "Content-Type") }
            req.setHTTPBody(b.bytes.toData())
        }
        val done = dispatch_semaphore_create(0)
        var data: NSData? = null
        var http: NSHTTPURLResponse? = null
        var error: NSError? = null
        session.dataTaskWithRequest(req) { d, resp, e ->
            data = d
            http = resp as? NSHTTPURLResponse
            error = e
            dispatch_semaphore_signal(done)
        }.resume()
        dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)
        error?.let { throw it.toException() }
        val h = http ?: throw IOException("Réponse invalide")
        return Response(h.statusCode.toInt(), data?.let { ResponseBody(it) })
    }

    private fun NSError.toException(): IOException = when (code.toInt()) {
        -1003, -1006 -> UnknownHostException(localizedDescription)
        -1001 -> SocketTimeoutException(localizedDescription)
        -1004, -1005, -1009 -> ConnectException(localizedDescription)
        else -> IOException(localizedDescription)
    }

    class Builder {
        internal val interceptors = ArrayList<Interceptor>()
        internal var readTimeout = 60.0
        fun connectTimeout(v: Long, u: TimeUnit) = this
        fun readTimeout(v: Long, u: TimeUnit) = apply { readTimeout = if (u == TimeUnit.SECONDS) v.toDouble() else v / 1000.0 }
        fun followRedirects(b: Boolean) = this
        fun followSslRedirects(b: Boolean) = this
        fun retryOnConnectionFailure(b: Boolean) = this
        fun addInterceptor(i: Interceptor) = apply { interceptors += i }
        fun build() = OkHttpClient(this)
    }
}

/** Banc d'essai uniquement : redirige la base de synchro vers le faux serveur (variable absente sur un vrai iPhone). */
private val testRewrite: Pair<String, String>? by lazy {
    (NSProcessInfo.processInfo.environment["SAMOTH_TEST_REWRITE"] as? String)?.let { it.substringBefore("=>") to it.substringAfter("=>") }
}

private fun toUrl(raw: String): NSURL {
    val s = testRewrite?.let { (from, to) -> if (raw.startsWith(from)) to + raw.removePrefix(from) else raw } ?: raw
    NSURL.URLWithString(s)?.let { return it }
    val allowed = NSMutableCharacterSet()
    allowed.formUnionWithCharacterSet(NSCharacterSet.URLQueryAllowedCharacterSet)
    allowed.addCharactersInString("%#")
    @Suppress("CAST_NEVER_SUCCEEDS")
    val escaped = (s as NSString).stringByAddingPercentEncodingWithAllowedCharacters(allowed)
    return escaped?.let { NSURL.URLWithString(it) } ?: throw IOException("Adresse invalide")
}

private fun ByteArray.toData(): NSData = memScoped {
    if (isEmpty()) NSData() else NSData.create(bytes = allocArrayOf(this@toData), length = size.convert())
}
