package android.content.pm

class PackageManager {
    fun hasSystemFeature(name: String): Boolean = name == FEATURE_TOUCHSCREEN
    companion object {
        const val FEATURE_LEANBACK = "leanback"
        const val FEATURE_TOUCHSCREEN = "touchscreen"
    }
}

object ActivityInfo {
    const val SCREEN_ORIENTATION_UNSPECIFIED = -1
    const val SCREEN_ORIENTATION_SENSOR_LANDSCAPE = 6
}
