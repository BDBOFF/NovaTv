package android.view

import android.content.Context
import platform.UIKit.UIScreen
import platform.UIKit.UIView

abstract class View(val context: Context) {
    abstract val nativeView: UIView
    var isFocusable = false
    var isFocusableInTouchMode = false
    var keepScreenOn = false
}

abstract class ViewGroup(context: Context) : View(context) {
    var descendantFocusability = 0
    companion object {
        const val FOCUS_BLOCK_DESCENDANTS = 1
    }
}

object WindowManager {
    class LayoutParams(var screenBrightness: Float) {
        companion object {
            const val BRIGHTNESS_OVERRIDE_NONE = -1f
        }
    }
}

class Window {
    val decorView = Unit
    private var original: Double? = null

    var attributes: WindowManager.LayoutParams
        get() = WindowManager.LayoutParams(UIScreen.mainScreen.brightness.toFloat())
        set(v) {
            val screen = UIScreen.mainScreen
            if (v.screenBrightness < 0f) {
                original?.let { screen.brightness = it }
                original = null
            } else {
                if (original == null) original = screen.brightness
                screen.brightness = v.screenBrightness.toDouble()
            }
        }
}
