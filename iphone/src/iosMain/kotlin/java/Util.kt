package java.util

import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.NSUUID
import platform.Foundation.displayNameForKey
import platform.Foundation.NSLocaleLanguageCode
import platform.Foundation.systemTimeZone
import platform.Foundation.timeZoneWithName

class Date(val time: Long)

class Locale(val language: String) {
    fun getDisplayLanguage(inLocale: Locale): String =
        NSLocale(inLocale.language).displayNameForKey(NSLocaleLanguageCode, language) ?: ""
    companion object {
        val US = Locale("en_US_POSIX")
        val FRANCE = Locale("fr_FR")
        val FRENCH = Locale("fr")
        val ROOT = US
    }
}

class TimeZone internal constructor(internal val ns: NSTimeZone, val id: String) {
    companion object {
        fun getDefault() = TimeZone(NSTimeZone.systemTimeZone, "")
        fun getTimeZone(id: String): TimeZone =
            TimeZone(NSTimeZone.timeZoneWithName(id) ?: NSTimeZone.timeZoneWithName("GMT")!!, id)
    }
}

internal fun TimeZone.native() = ns

class UUID private constructor(private val s: String) {
    override fun toString() = s
    companion object {
        fun randomUUID() = UUID(NSUUID().UUIDString.lowercase())
    }
}

class Calendar private constructor() {
    fun get(field: Int): Int = year
    companion object {
        const val YEAR = 1
        private val year: Int by lazy { NSCalendar.currentCalendar.component(NSCalendarUnitYear, NSDate()).toInt() }
        fun getInstance() = Calendar()
    }
}

object Collections {
    fun <E> newSetFromMap(map: MutableMap<E, Boolean>): MutableSet<E> = object : AbstractMutableSet<E>() {
        override val size: Int get() = map.size
        override fun add(element: E): Boolean = map.put(element, true) == null
        override fun remove(element: E): Boolean = map.remove(element) != null
        override fun contains(element: E): Boolean = map.containsKey(element)
        override fun clear() = map.clear()
        override fun iterator(): MutableIterator<E> = map.keys.toMutableSet().iterator()
    }
}
