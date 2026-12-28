package android.media

import com.nova.tv.ios.Host

class AudioManager {
    private var level = -1
    fun getStreamMaxVolume(stream: Int) = MAX
    fun getStreamVolume(stream: Int): Int {
        if (level < 0) level = (Host.native.volume() * MAX + 0.5f).toInt()
        return level
    }
    fun setStreamVolume(stream: Int, v: Int, flags: Int) {
        level = v
        Host.native.setVolume(v.toFloat() / MAX)
    }
    companion object {
        const val STREAM_MUSIC = 3
        private const val MAX = 16
    }
}
