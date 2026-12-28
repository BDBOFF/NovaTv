import AVFoundation
import MobileVLCKit
import Shared
import UIKit

/// Vue de l'image : prévient quand sa taille change (rotation) pour recalculer zoom / étiré.
final class VideoView: UIView {
    var onLayout: (() -> Void)?
    override func layoutSubviews() {
        super.layoutSubviews()
        onLayout?()
    }
}

/// Moteur de lecture : VLC lit tous les formats des abonnements IPTV (MKV, TS, AC3, sous-titres).
final class VlcPlayer: NSObject, NativePlayer, VLCMediaPlayerDelegate {
    private let player = VLCMediaPlayer()
    private let video = VideoView()
    private var ended = false
    private var errored = false
    private var active = false
    private var muted = false
    private var mode: Int32 = 0

    override init() {
        super.init()
        video.backgroundColor = .black
        video.isUserInteractionEnabled = false
        video.onLayout = { [weak self] in self?.applyMode() }
        player.drawable = video
        player.delegate = self
    }

    var view: UIView { video }

    func load(url: String, userAgent: String, startMs: Int64, muted: Bool) {
        ended = false
        errored = false
        self.muted = muted
        guard let u = URL(string: url)
            ?? url.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed).flatMap(URL.init(string:)) else {
            errored = true
            return
        }
        if !muted { try? AVAudioSession.sharedInstance().setActive(true) }
        let media = VLCMedia(url: u)
        media.addOption(":http-user-agent=\(userAgent)")
        media.addOption(":http-reconnect")
        media.addOption(":network-caching=1500")
        if startMs > 0 { media.addOption(":start-time=\(Double(startMs) / 1000)") }
        if muted { media.addOption(":no-audio") }
        player.media = media
        active = true
        player.play()
    }

    func play() { if active && !player.isPlaying { player.play() } }
    func pause() { if active && player.canPause { player.pause() } }

    func stop() {
        active = false
        player.stop()
    }

    func seekTo(ms: Int64) {
        guard active else { return }
        player.time = VLCTime(int: Int32(clamping: ms))
    }

    func release() {
        active = false
        player.delegate = nil
        video.onLayout = nil
        player.stop()
        player.drawable = nil
    }

    func positionMs() -> Int64 { Int64(max(0, player.time.intValue)) }
    func durationMs() -> Int64 { Int64(max(0, player.media?.length.intValue ?? 0)) }

    func state() -> Int32 {
        if errored { return 4 }
        if ended { return 3 }
        if !active { return 0 }
        switch player.state {
        case .playing, .paused: return 2
        default: return 1
        }
    }

    func mediaPlayerStateChanged(_ n: Notification) {
        DispatchQueue.main.async { [self] in
            guard active else { return }
            switch player.state {
            case .error: errored = true
            case .ended: ended = true
            case .playing: applyMode()
            default: break
            }
        }
    }

    // MARK: Pistes

    func tracks() -> [NativeTrack] {
        guard active else { return [] }
        var info: [Int32: [String: Any]] = [:]
        for case let t as [String: Any] in player.media?.tracksInformation ?? [] {
            if let id = t[VLCMediaTracksInformationId] as? NSNumber { info[id.int32Value] = t }
        }
        func list(_ names: [Any]?, _ ids: [Any]?, _ type: Int32, _ current: Int32) -> [NativeTrack] {
            zip(names ?? [], ids ?? []).compactMap { name, id in
                guard let id = (id as? NSNumber)?.int32Value, id >= 0 else { return nil }
                let t = info[id]
                let language = t?[VLCMediaTracksInformationLanguage] as? String
                let description = t?[VLCMediaTracksInformationDescription] as? String
                // Sans langue connue, VLC donne au moins un nom (« Piste 1 »)
                let label = description ?? ((language ?? "").isEmpty ? name as? String : nil)
                return NativeTrack(
                    id: id, type: type, language: language, label: label,
                    codec: fourcc(t?[VLCMediaTracksInformationCodec] as? NSNumber),
                    channels: (t?[VLCMediaTracksInformationAudioChannelsNumber] as? NSNumber)?.int32Value ?? 0,
                    selected: id == current
                )
            }
        }
        return list(player.audioTrackNames, player.audioTrackIndexes, 1, player.currentAudioTrackIndex)
            + list(player.videoSubTitlesNames, player.videoSubTitlesIndexes, 3, player.currentVideoSubTitleIndex)
    }

    private func fourcc(_ n: NSNumber?) -> String? {
        guard let v = n?.uint32Value else { return nil }
        let bytes = (0..<4).map { UInt8((v >> (8 * $0)) & 0xff) }
        return String(bytes: bytes, encoding: .ascii)
    }

    func selectTrack(type: Int32, id: Int32) {
        guard active else { return }
        if type == 1 { player.currentAudioTrackIndex = id } else { player.currentVideoSubTitleIndex = id }
    }

    // MARK: Format d'image

    func setResizeMode(mode: Int32) {
        self.mode = mode
        applyMode()
    }

    private func applyMode() {
        let s = video.bounds.size
        guard s.width > 0, s.height > 0 else { return }
        let ratio = "\(Int(s.width)):\(Int(s.height))"
        set(ratio: mode == 3 ? ratio : nil, crop: mode == 4 ? ratio : nil)
    }

    private func set(ratio: String?, crop: String?) {
        // VLC recopie le texte : on libère le nôtre aussitôt
        let r = ratio.flatMap { strdup($0) }
        let c = crop.flatMap { strdup($0) }
        player.videoAspectRatio = r
        player.videoCropGeometry = c
        free(r)
        free(c)
    }
}
