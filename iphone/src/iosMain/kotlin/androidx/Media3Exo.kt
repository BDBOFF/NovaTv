package androidx.media3.exoplayer

import android.content.Context
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.nova.tv.data.Http
import com.nova.tv.ios.Host
import com.nova.tv.ios.NativeTrack
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Même mode d'emploi qu'ExoPlayer, mais la lecture est faite par VLC : il lit le MKV, l'AC3 et les
 * flux .ts des abonnements IPTV, que le lecteur d'Apple refuse.
 */
class ExoPlayer private constructor() : Player {
    class Builder(context: Context) {
        fun setMediaSourceFactory(f: DefaultMediaSourceFactory) = this
        fun build() = ExoPlayer()
    }

    internal val native = Host.native.createPlayer()
    private val scope = MainScope()
    private val listeners = ArrayList<Player.Listener>()

    private var item: MediaItem? = null
    private var startMs = 0L
    private var loaded = false
    private var state = Player.STATE_IDLE
    private var failed = false
    private var firstFrame = false
    private var trackKey = ""
    private var seekTarget = -1L
    private var seekAge = 0
    private var lastPos = 0L
    private var lastDuration = 0L
    private var stalled = 0
    private var released = false

    var volume = 1f
    var playWhenReady = false
        set(v) {
            field = v
            if (loaded) if (v) native.play() else native.pause()
            publishPlaying()
        }
    var isPlaying = false
        private set

    val duration: Long get() = lastDuration
    val currentPosition: Long get() = if (seekTarget >= 0) seekTarget else lastPos

    override var trackSelectionParameters = TrackSelectionParameters(emptyMap())
        set(v) {
            val old = field.choice
            field = v
            if (loaded) v.choice.forEach { (type, id) -> if (old[type] != id) native.selectTrack(type, id) }
        }

    init {
        scope.launch {
            while (true) {
                delay(250)
                if (loaded) poll()
            }
        }
    }

    fun addListener(l: Player.Listener) { listeners += l }
    fun removeListener(l: Player.Listener) { listeners -= l }

    fun setMediaItem(m: MediaItem, start: Long = 0L) {
        if (loaded) native.stop()
        loaded = false
        item = m
        startMs = start
        lastPos = start
        lastDuration = 0
        seekTarget = -1
        firstFrame = false
        trackKey = ""
        // Un choix de piste vaut pour une vidéo : les numéros changent d'une vidéo à l'autre
        trackSelectionParameters = TrackSelectionParameters(emptyMap())
        emit { onTracksChanged(Tracks.EMPTY) }
    }

    fun clearMediaItems() { item = null }

    fun prepare() {
        val m = item ?: return
        if (loaded && !failed && state != Player.STATE_ENDED) return
        failed = false
        stalled = 0
        loaded = true
        changeState(Player.STATE_BUFFERING)
        native.load(m.uri, Http.userAgent, startMs, volume == 0f)
        if (!playWhenReady) native.pause()
    }

    fun play() { playWhenReady = true }
    fun pause() { playWhenReady = false }

    fun stop() {
        if (loaded) native.stop()
        loaded = false
        changeState(Player.STATE_IDLE)
    }

    fun seekTo(ms: Long) {
        val target = ms.coerceAtLeast(0)
        startMs = target
        if (!loaded || state == Player.STATE_IDLE) { lastPos = target; return }
        if (state == Player.STATE_ENDED) { prepare(); return }
        seekTarget = target
        seekAge = 0
        native.seekTo(target)
    }

    fun seekToDefaultPosition() { startMs = 0; lastPos = 0; seekTarget = -1 }

    fun release() {
        if (released) return
        released = true
        scope.cancel()
        listeners.clear()
        loaded = false
        native.dispose()
    }

    private inline fun emit(block: Player.Listener.() -> Unit) = listeners.toList().forEach { it.block() }

    private fun changeState(s: Int) {
        if (s != state) {
            state = s
            emit { onPlaybackStateChanged(s) }
        }
        publishPlaying()
    }

    private fun publishPlaying() {
        val p = playWhenReady && state == Player.STATE_READY
        if (p != isPlaying) {
            isPlaying = p
            emit { onIsPlayingChanged(p) }
        }
    }

    private fun poll() {
        val s = native.state()
        if (s == 4 || (s == 3 && lastDuration <= 0)) return fail()
        native.durationMs().let { if (it > 0) lastDuration = it }
        if (s == 3) {
            lastPos = lastDuration
            seekTarget = -1
            changeState(Player.STATE_ENDED)
            return
        }
        val pos = native.positionMs()
        val moved = pos != lastPos && pos > 0
        if (seekTarget >= 0) {
            // VLC met un instant à rejoindre la nouvelle position : on affiche la cible en attendant
            if (kotlin.math.abs(pos - seekTarget) < 3000 || ++seekAge > 24) { seekTarget = -1; lastPos = pos }
        } else if (pos > 0) lastPos = pos
        stalled = if (moved) 0 else stalled + 1
        when {
            !playWhenReady -> if (s == 2) changeState(Player.STATE_READY)
            moved -> {
                startMs = lastPos
                changeState(Player.STATE_READY)
                if (!firstFrame) {
                    firstFrame = true
                    emit { onRenderedFirstFrame() }
                }
            }
            stalled > 8 -> changeState(Player.STATE_BUFFERING)
        }
        // Aucune image après 45 s : on affiche l'erreur plutôt qu'un chargement sans fin
        if (playWhenReady && stalled > 180) return fail()
        updateTracks(native.tracks())
    }

    private fun updateTracks(list: List<NativeTrack>) {
        val key = list.joinToString("|") { "${it.type}:${it.id}:${it.selected}:${it.label}:${it.language}" }
        if (key == trackKey) return
        trackKey = key
        val t = Tracks(list.map {
            Tracks.Group(it.type, TrackGroup(it.type, listOf(it.id)), Format(it.language, it.label, mime(it.codec), it.channels), it.selected)
        })
        emit { onTracksChanged(t) }
    }

    private fun mime(codec: String?): String? = when (codec?.trim()?.lowercase()) {
        "a52", "ac-3", "ac3" -> MimeTypes.AUDIO_AC3
        "eac3", "ec-3" -> MimeTypes.AUDIO_E_AC3
        "dts", "dtsh" -> MimeTypes.AUDIO_DTS
        "mp4a", "aac" -> MimeTypes.AUDIO_AAC
        else -> null
    }

    /** VLC ne dit pas pourquoi il échoue : on interroge le serveur pour afficher le bon message. */
    private fun fail() {
        if (failed) return
        failed = true
        native.stop()
        loaded = false
        changeState(Player.STATE_IDLE)
        val url = item?.uri ?: return
        scope.launch {
            val code = runCatching { probe(url) }.getOrElse {
                if (it is java.net.SocketTimeoutException) PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                else PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
            }
            if (failed && item?.uri == url) emit { onPlayerError(PlaybackException(code)) }
        }
    }

    private suspend fun probe(url: String): Int {
        val status = com.nova.tv.ios.httpStatus(url, Http.userAgent)
        return if (status in 200..399) PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
        else PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
    }
}
