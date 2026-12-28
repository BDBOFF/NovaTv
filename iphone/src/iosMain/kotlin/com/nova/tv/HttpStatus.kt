package com.nova.tv.ios

import java.net.ConnectException
import java.net.SocketTimeoutException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionResponseCancel
import platform.Foundation.NSURLSessionResponseDisposition
import platform.Foundation.NSURLSessionTask
import platform.Foundation.setValue
import platform.darwin.NSObject

/** Code HTTP d'un flux, en coupant dès la réponse (un direct ne se termine jamais). */
suspend fun httpStatus(url: String, userAgent: String): Int = suspendCancellableCoroutine { cont ->
    val ns = NSURL.URLWithString(url)
    if (ns == null) {
        cont.resumeWithException(ConnectException("Adresse invalide"))
        return@suspendCancellableCoroutine
    }
    var answered = false
    val delegate = object : NSObject(), NSURLSessionDataDelegateProtocol {
        override fun URLSession(
            session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveResponse: NSURLResponse,
            completionHandler: (NSURLSessionResponseDisposition) -> Unit,
        ) {
            completionHandler(NSURLSessionResponseCancel)
            if (!answered) {
                answered = true
                cont.resume((didReceiveResponse as? NSHTTPURLResponse)?.statusCode?.toInt() ?: 0)
            }
        }

        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
            if (!answered) {
                answered = true
                val m = didCompleteWithError?.localizedDescription
                cont.resumeWithException(if (didCompleteWithError?.code?.toInt() == -1001) SocketTimeoutException(m) else ConnectException(m))
            }
            session.finishTasksAndInvalidate()
        }
    }
    val conf = NSURLSessionConfiguration.ephemeralSessionConfiguration
    conf.timeoutIntervalForRequest = 10.0
    val session = NSURLSession.sessionWithConfiguration(conf, delegate, platform.Foundation.NSOperationQueue.mainQueue)
    val req = NSMutableURLRequest(uRL = ns)
    req.setValue(userAgent, forHTTPHeaderField = "User-Agent")
    session.dataTaskWithRequest(req).resume()
}
