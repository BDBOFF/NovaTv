package android.app

import android.content.Context
import android.content.pm.ActivityInfo
import android.view.Window
import com.nova.tv.ios.Host

class Application : Context()

class UiModeManager {
    val currentModeType = 1
}

class Activity : Context() {
    val window = Window()

    /** Paysage forcé pendant la lecture, comme sur le téléphone Android. */
    var requestedOrientation: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        set(v) {
            field = v
            Host.native.setLandscape(v == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        }

    /** Une appli iPhone ne se ferme pas elle-même. */
    fun finish() {}
}
