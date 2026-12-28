package com.nova.tv.ios

import platform.UIKit.UIView

/** Ce que la partie Swift de l'appli fournit (moteur VLC, rotation, volume). */
interface NativeHost {
    fun createPlayer(): NativePlayer
    fun setFullscreen(on: Boolean)
    fun setLandscape(on: Boolean)
    fun setVolume(level: Float)
    fun volume(): Float
}

/** type : 1 = audio, 3 = sous-titres (mêmes numéros que Media3). */
class NativeTrack(
    val id: Int, val type: Int, val language: String?, val label: String?,
    val codec: String?, val channels: Int, val selected: Boolean,
)

interface NativePlayer {
    val view: UIView
    fun load(url: String, userAgent: String, startMs: Long, muted: Boolean)
    fun play()
    fun pause()
    fun stop()
    fun seekTo(ms: Long)
    fun dispose()
    fun positionMs(): Long
    fun durationMs(): Long
    /** 0 = arrêté, 1 = chargement, 2 = prêt, 3 = terminé, 4 = erreur. */
    fun state(): Int
    fun tracks(): List<NativeTrack>
    /** id = -1 : désactiver. */
    fun selectTrack(type: Int, id: Int)
    /** 0 = adapté, 3 = étiré, 4 = zoom (mêmes numéros que Media3). */
    fun setResizeMode(mode: Int)
}

object Host {
    lateinit var native: NativeHost
}
