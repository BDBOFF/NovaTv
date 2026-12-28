package androidx.media3.common

object C {
    const val TRACK_TYPE_AUDIO = 1
    const val TRACK_TYPE_TEXT = 3
}

object MimeTypes {
    const val APPLICATION_M3U8 = "application/x-mpegURL"
    const val AUDIO_AC3 = "audio/ac3"
    const val AUDIO_E_AC3 = "audio/eac3"
    const val AUDIO_E_AC3_JOC = "audio/eac3-joc"
    const val AUDIO_DTS = "audio/vnd.dts"
    const val AUDIO_DTS_HD = "audio/vnd.dts.hd"
    const val AUDIO_AAC = "audio/mp4a-latm"
}

class MediaItem private constructor(val uri: String) {
    class Builder {
        private var uri = ""
        fun setUri(u: String) = apply { uri = u }
        fun setMimeType(m: String) = this
        fun build() = MediaItem(uri)
    }
}

class Format(val language: String?, val label: String?, val sampleMimeType: String?, val channelCount: Int)

class TrackGroup(val type: Int, val ids: List<Int>)

class TrackSelectionOverride(val group: TrackGroup, val index: Int)

class Tracks(val groups: List<Group>) {
    class Group(val type: Int, val mediaTrackGroup: TrackGroup, private val format: Format, private val selected: Boolean) {
        val length = 1
        fun isTrackSupported(i: Int) = true
        fun isTrackSelected(i: Int) = selected
        fun getTrackFormat(i: Int) = format
    }
    companion object {
        val EMPTY = Tracks(emptyList())
    }
}

class PlaybackException(val errorCode: Int) : Exception("Lecture impossible") {
    val errorCodeName: String get() = "VLC"
    companion object {
        const val ERROR_CODE_UNSPECIFIED = 1000
        const val ERROR_CODE_BEHIND_LIVE_WINDOW = 1002
        const val ERROR_CODE_IO_NETWORK_CONNECTION_FAILED = 2001
        const val ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT = 2002
        const val ERROR_CODE_IO_BAD_HTTP_STATUS = 2004
        const val ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED = 3003
        const val ERROR_CODE_DECODER_INIT_FAILED = 4001
        const val ERROR_CODE_DECODING_FORMAT_UNSUPPORTED = 4005
    }
}

class TrackSelectionParameters internal constructor(internal val choice: Map<Int, Int>) {
    fun buildUpon() = Builder(choice)
    class Builder internal constructor(base: Map<Int, Int>) {
        private val m = base.toMutableMap()
        fun setTrackTypeDisabled(type: Int, off: Boolean) = apply { if (off) m[type] = -1 else if (m[type] == -1) m.remove(type) }
        fun setOverrideForType(o: TrackSelectionOverride) = apply { m[o.group.type] = o.group.ids[o.index] }
        fun build() = TrackSelectionParameters(m)
    }
}

interface Player {
    interface Listener {
        fun onIsPlayingChanged(playing: Boolean) {}
        fun onPlaybackStateChanged(state: Int) {}
        fun onPlayerError(e: PlaybackException) {}
        fun onTracksChanged(t: Tracks) {}
        fun onRenderedFirstFrame() {}
    }
    var trackSelectionParameters: TrackSelectionParameters

    companion object {
        const val STATE_IDLE = 1
        const val STATE_BUFFERING = 2
        const val STATE_READY = 3
        const val STATE_ENDED = 4
    }
}
