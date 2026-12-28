package androidx.core.view

import android.view.Window
import com.nova.tv.ios.Host

object WindowCompat {
    fun getInsetsController(window: Window, view: Any) = WindowInsetsControllerCompat()
}

class WindowInsetsControllerCompat {
    var systemBarsBehavior = 0
    fun hide(types: Int) = Host.native.setFullscreen(true)
    fun show(types: Int) = Host.native.setFullscreen(false)
    companion object {
        const val BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE = 2
    }
}

object WindowInsetsCompat {
    object Type {
        fun systemBars() = 3
        fun navigationBars() = 2
    }
}
