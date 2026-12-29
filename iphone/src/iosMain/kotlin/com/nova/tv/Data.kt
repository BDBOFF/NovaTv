package com.nova.tv.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.nova.tv.BuildConfig
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

data class UpdateInfo(val version: Int, val url: String)

/**
 * Même bouton de mise à jour que sur Android, mais iOS interdit à une appli de s'installer elle-même :
 * on ouvre la page de la nouvelle version, à installer avec Sideloadly.
 */
object Updater {
    private const val REPO = "BDBOFF/SamothTV"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var page: String? = null

    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val body = Http.get(
                "https://api.github.com/repos/$REPO/releases?per_page=40",
                mapOf("Accept" to "application/vnd.github+json"),
            )
            json.parseToJsonElement(body).items().mapNotNull { it.obj() }.mapNotNull { o ->
                val v = o.s("tag_name")?.takeIf { it.startsWith("ios-") }?.removePrefix("ios-")?.toIntOrNull()
                val url = o.s("html_url")
                if (v != null && url != null && v > BuildConfig.VERSION_CODE) UpdateInfo(v, url) else null
            }.maxByOrNull { it.version }
        }.getOrNull()
    }

    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File {
        page = info.url
        return File(context.cacheDir, "maj")
    }

    fun install(context: Context, file: File): Boolean {
        val url = page ?: return true
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
        }
        return true
    }
}

/** La saisie par QR code n'existe que sur la TV : sur iPhone on tape directement. */
class PhoneForm(page: (token: String) -> String, onSubmit: (Map<String, String>) -> Unit) {
    fun start(): String? = null
    fun stop() {}
    companion object {
        fun loginPage(token: String) = ""
        fun licensePage(token: String) = ""
    }
}
