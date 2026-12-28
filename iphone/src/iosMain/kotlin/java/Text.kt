package java.text

import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.native
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSString
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.decomposedStringWithCanonicalMapping
import platform.Foundation.timeIntervalSince1970

class ParseException(message: String) : Exception(message)

private val formatters = ConcurrentHashMap<String, NSDateFormatter>()

class SimpleDateFormat(private val pattern: String, private val locale: Locale) {
    var timeZone: TimeZone = TimeZone.getDefault()

    private val ns: NSDateFormatter
        get() = formatters.getOrPut("$pattern|${locale.language}|${timeZone.id}") {
            NSDateFormatter().also {
                it.locale = NSLocale(locale.language)
                it.timeZone = timeZone.native()
                it.dateFormat = pattern
            }
        }

    fun format(d: Date): String = ns.stringFromDate(NSDate.dateWithTimeIntervalSince1970(d.time / 1000.0))
    fun format(ms: Long): String = format(Date(ms))
    fun parse(s: String): Date? =
        ns.dateFromString(s)?.let { Date((it.timeIntervalSince1970 * 1000).toLong()) } ?: throw ParseException("Date illisible : $s")
}

object Normalizer {
    enum class Form { NFD }

    fun normalize(s: String, form: Form): String {
        @Suppress("CAST_NEVER_SUCCEEDS")
        return (s as NSString).decomposedStringWithCanonicalMapping
    }
}
