package androidx.media3.ui

import android.content.Context
import android.view.ViewGroup
import androidx.media3.exoplayer.ExoPlayer
import platform.UIKit.UIView

object AspectRatioFrameLayout {
    const val RESIZE_MODE_FIT = 0
    const val RESIZE_MODE_FILL = 3
    const val RESIZE_MODE_ZOOM = 4
}

class PlayerView(context: Context) : ViewGroup(context) {
    var useController = false
    var player: ExoPlayer? = null
        set(v) {
            field = v
            v?.native?.setResizeMode(resizeMode)
        }
    var resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT
        set(v) {
            field = v
            player?.native?.setResizeMode(v)
        }
    override val nativeView: UIView get() = player?.native?.view ?: UIView()
    fun setShowBuffering(mode: Int) {}
    fun setShutterBackgroundColor(color: Int) {}
    companion object {
        const val SHOW_BUFFERING_NEVER = 0
    }
}
