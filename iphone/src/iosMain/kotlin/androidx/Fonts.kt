package androidx.compose.ui.text.font

import java.io.File
import java.io.IOException
import platform.Foundation.NSBundle

/** Mêmes fichiers de police que l'APK, copiés dans l'appli iPhone. */
fun Font(resId: Int, weight: FontWeight): Font {
    val name = com.nova.tv.R.font.names[resId]
    val path = NSBundle.mainBundle.pathForResource(name, "otf") ?: throw IOException("Police $name absente")
    val f = File(path)
    val bytes = ByteArray(f.length().toInt())
    f.inputStream().use { it.read(bytes) }
    return androidx.compose.ui.text.platform.Font(name, bytes, weight)
}
