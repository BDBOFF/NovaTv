import AVFoundation
import MobileVLCKit
import SwiftUI

struct Track: Identifiable {
    let id: Int32
    let name: String
}

final class PlayerModel: ObservableObject {
    let player = VLCMediaPlayer()
    @Published var isPlaying = false
    @Published var failed = false
    @Published var started = false
    @Published var seconds: Double = 0
    @Published var duration: Double = 0
    @Published var audio: [Track] = []
    @Published var subtitles: [Track] = []
    var seeking = false
    private var timer: Timer?
    var onProgress: ((Double, Double) -> Void)?
    private var backgroundObserver: NSObjectProtocol?

    func start(_ url: URL) {
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
        try? AVAudioSession.sharedInstance().setActive(true)
        UIApplication.shared.isIdleTimerDisabled = true
        let media = VLCMedia(url: url)
        media.addOption(":http-user-agent=\(XtreamClient.userAgent)")
        media.addOption(":network-caching=1500")
        failed = false
        started = false
        player.media = media
        player.play()
        timer?.invalidate()
        lastProgressSave = Date()
        if let backgroundObserver { NotificationCenter.default.removeObserver(backgroundObserver) }
        backgroundObserver = NotificationCenter.default.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in self?.saveCurrent(force: true) }
        timer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in self?.tick() }
    }

    private func tick() {
        isPlaying = player.isPlaying
        if player.state == .error { failed = true }
        let now = Double(player.time.intValue) / 1000
        if now > 0 { started = true }
        if !seeking { seconds = max(0, now) }
        duration = max(0, Double(player.media?.length.intValue ?? 0) / 1000)
        saveCurrent(force: false)
        audio = tracks(player.audioTrackNames, player.audioTrackIndexes)
        subtitles = tracks(player.videoSubTitlesNames, player.videoSubTitlesIndexes)
    }

    private func tracks(_ names: [Any]?, _ ids: [Any]?) -> [Track] {
        zip(names ?? [], ids ?? []).compactMap { name, id in
            guard let name = name as? String, let id = id as? NSNumber else { return nil }
            return Track(id: id.int32Value, name: name)
        }
    }

    func toggle() { if player.isPlaying { player.pause() } else { player.play() } }

    func seek(to value: Double) {
        let target = min(max(0, value), max(0, duration - 1))
        player.time = VLCTime(int: Int32(target * 1000))
        seconds = target
    }

    private var lastProgressSave = Date.distantPast

    private func saveCurrent(force: Bool = false) {
        let now = Date()
        guard force || now.timeIntervalSince(lastProgressSave) >= 15 else { return }
        lastProgressSave = now
        onProgress?(max(0, Double(player.time.intValue) / 1000), max(0, Double(player.media?.length.intValue ?? 0) / 1000))
    }

    func stop() {
        saveCurrent(force: true)
        if let backgroundObserver { NotificationCenter.default.removeObserver(backgroundObserver); self.backgroundObserver = nil }
        timer?.invalidate()
        timer = nil
        player.stop()
        UIApplication.shared.isIdleTimerDisabled = false
    }
}

struct VideoSurface: UIViewRepresentable {
    let player: VLCMediaPlayer

    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.backgroundColor = .black
        view.isUserInteractionEnabled = false
        player.drawable = view
        return view
    }

    func updateUIView(_ uiView: UIView, context: Context) {}
}

struct PlayerView: View {
    let request: PlayRequest
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var appModel: AppModel
    @StateObject private var model = PlayerModel()
    @State private var controls = true

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            VideoSurface(player: model.player).ignoresSafeArea()
            Color.clear.contentShape(Rectangle()).ignoresSafeArea().onTapGesture { controls.toggle() }
            if model.failed {
                VStack(spacing: 12) {
                    Text("Lecture impossible").font(.headline)
                    Button("Réessayer") { model.start(request.url) }.buttonStyle(.borderedProminent)
                }
            } else if !model.started {
                ProgressView().scaleEffect(1.5).allowsHitTesting(false)
            }
            if controls { overlay }
        }
        .foregroundColor(.white)
        .statusBarHidden(!controls)
        .onAppear {
            model.onProgress = { position, duration in appModel.saveProgress(request, position: position, duration: duration) }
            model.start(request.url)
            if request.startPosition > 0 {
                DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) { model.seek(to: request.startPosition) }
            }
        }
        .onDisappear { model.stop() }
    }

    private var overlay: some View {
        VStack {
            HStack(spacing: 20) {
                Button { dismiss() } label: { Image(systemName: "xmark").font(.title2).padding(8) }
                Text(request.title).font(.headline).lineLimit(1)
                Spacer()
                if model.audio.count > 1 {
                    trackMenu("waveform", model.audio) { model.player.currentAudioTrackIndex = $0 }
                }
                if !model.subtitles.isEmpty {
                    trackMenu("captions.bubble", model.subtitles) { model.player.currentVideoSubTitleIndex = $0 }
                }
            }
            Spacer()
            HStack(spacing: 44) {
                if !request.isLive {
                    Button { model.seek(to: model.seconds - 10) } label: { Image(systemName: "gobackward.10") }
                }
                Button { model.toggle() } label: { Image(systemName: model.isPlaying ? "pause.fill" : "play.fill") }
                if !request.isLive {
                    Button { model.seek(to: model.seconds + 10) } label: { Image(systemName: "goforward.10") }
                }
            }
            .font(.system(size: 34))
            if !request.isLive && model.duration > 0 {
                HStack {
                    Text(clock(model.seconds))
                    Slider(value: $model.seconds, in: 0...max(1, model.duration)) { editing in
                        model.seeking = editing
                        if !editing { model.seek(to: model.seconds) }
                    }
                    Text(clock(model.duration))
                }
                .font(.caption.monospacedDigit())
            }
        }
        .padding()
    }

    private func trackMenu(_ icon: String, _ tracks: [Track], select: @escaping (Int32) -> Void) -> some View {
        Menu {
            ForEach(tracks) { track in Button(track.name) { select(track.id) } }
        } label: { Image(systemName: icon).font(.title3) }
    }

    private func clock(_ value: Double) -> String {
        let t = Int(value)
        return t >= 3600
            ? String(format: "%d:%02d:%02d", t / 3600, t / 60 % 60, t % 60)
            : String(format: "%d:%02d", t / 60, t % 60)
    }
}
