package android.content

import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import java.io.File
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSNumber
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIApplication

class ActivityNotFoundException : RuntimeException("Aucune application pour ouvrir ce lien")

open class Context {
    val packageManager = PackageManager()
    val cacheDir: File by lazy {
        File(NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String)
    }

    fun getSharedPreferences(name: String, mode: Int) = SharedPreferences(name)

    fun getSystemService(name: String): Any? =
        if (name == AUDIO_SERVICE) android.media.AudioManager() else null

    fun startActivity(intent: Intent) {
        val url = NSURL.URLWithString(intent.data.toString().replace("vnd.youtube:", "youtube://"))
            ?: throw ActivityNotFoundException()
        val app = UIApplication.sharedApplication
        if (!app.canOpenURL(url)) throw ActivityNotFoundException()
        app.openURL(url, emptyMap<Any?, Any?>(), null)
    }

    companion object {
        const val MODE_PRIVATE = 0
        const val AUDIO_SERVICE = "audio"
        const val UI_MODE_SERVICE = "uimode"
    }
}

class Intent(val action: String, val data: Uri) {
    fun addFlags(flags: Int) = this
    companion object {
        const val ACTION_VIEW = "view"
        const val FLAG_ACTIVITY_NEW_TASK = 1
    }
}

/** Réglages de l'appli, enregistrés dans les préférences iOS. */
class SharedPreferences(private val name: String) {
    private val d = NSUserDefaults.standardUserDefaults
    private fun k(key: String) = "$name.$key"

    fun getString(key: String, def: String?): String? = d.stringForKey(k(key)) ?: def
    fun getBoolean(key: String, def: Boolean): Boolean =
        if (d.objectForKey(k(key)) == null) def else d.boolForKey(k(key))

    fun edit() = Editor()

    inner class Editor {
        fun putString(key: String, v: String?) = apply {
            if (v == null) d.removeObjectForKey(k(key)) else d.setObject(v, forKey = k(key))
        }
        fun putBoolean(key: String, v: Boolean) = apply { d.setBool(v, forKey = k(key)) }
        fun apply() {}
    }
}
