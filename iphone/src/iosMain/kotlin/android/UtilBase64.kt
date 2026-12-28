package android.util

import org.xmlpull.v1.XmlPullParser
import kotlin.io.encoding.Base64 as K

object Base64 {
    const val DEFAULT = 0
    private val codec = K.Mime.withPadding(K.PaddingOption.PRESENT_OPTIONAL)
    fun decode(s: String, flags: Int): ByteArray = codec.decode(s)
}

object Xml {
    fun newPullParser() = XmlPullParser()
}
