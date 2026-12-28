import AVFoundation
import MediaPlayer
import Shared
import UIKit

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    private var background: UIBackgroundTaskIdentifier = .invalid

    func application(_ app: UIApplication, didFinishLaunchingWithOptions o: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
        let w = UIWindow(frame: UIScreen.main.bounds)
        w.backgroundColor = .black
        w.rootViewController = RootController()
        w.makeKeyAndVisible()
        window = w
        return true
    }

    /// Laisse le temps à la synchro (reprise, favoris) de partir vers la TV avant qu'iOS ne fige l'appli.
    func applicationDidEnterBackground(_ app: UIApplication) {
        endBackground(app)
        background = app.beginBackgroundTask { [weak self] in self?.endBackground(app) }
        DispatchQueue.main.asyncAfter(deadline: .now() + 15) { [weak self] in self?.endBackground(app) }
    }

    func applicationWillEnterForeground(_ app: UIApplication) { endBackground(app) }

    private func endBackground(_ app: UIApplication) {
        guard background != .invalid else { return }
        app.endBackgroundTask(background)
        background = .invalid
    }
}

/// Contient l'interface partagée avec Android ; gère la rotation, la barre d'état et le volume.
final class RootController: UIViewController, NativeHost {
    private var fullscreen = false
    private var landscape = false
    private let volumeView = MPVolumeView(frame: CGRect(x: -2000, y: -2000, width: 100, height: 40))
    private lazy var content = MainKt.mainViewController(host: self)

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        addChild(content)
        content.view.frame = view.bounds
        content.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(content.view)
        content.didMove(toParent: self)
        // Présent hors de l'écran : c'est ce qui permet de régler le volume sans l'affichage d'iOS
        view.insertSubview(volumeView, at: 0)
    }

    override var prefersStatusBarHidden: Bool { fullscreen }
    override var preferredStatusBarStyle: UIStatusBarStyle { .lightContent }
    override var prefersHomeIndicatorAutoHidden: Bool { fullscreen }
    override var childForStatusBarHidden: UIViewController? { nil }
    override var childForStatusBarStyle: UIViewController? { nil }
    override var childForHomeIndicatorAutoHidden: UIViewController? { nil }
    override var supportedInterfaceOrientations: UIInterfaceOrientationMask {
        landscape ? .landscape : (UIDevice.current.userInterfaceIdiom == .pad ? .all : .allButUpsideDown)
    }

    func createPlayer() -> NativePlayer { VlcPlayer() }

    func setFullscreen(on: Bool) {
        fullscreen = on
        setNeedsStatusBarAppearanceUpdate()
        setNeedsUpdateOfHomeIndicatorAutoHidden()
    }

    func setLandscape(on: Bool) {
        landscape = on
        if #available(iOS 16.0, *) {
            setNeedsUpdateOfSupportedInterfaceOrientations()
            let phone = UIDevice.current.userInterfaceIdiom == .phone
            view.window?.windowScene?.requestGeometryUpdate(
                .iOS(interfaceOrientations: on ? .landscape : (phone ? .portrait : .all))
            ) { _ in }
        } else {
            let o: UIInterfaceOrientation = on ? .landscapeRight : .portrait
            UIDevice.current.setValue(o.rawValue, forKey: "orientation")
            UIViewController.attemptRotationToDeviceOrientation()
        }
    }

    func setVolume(level: Float) {
        guard let slider = volumeView.subviews.compactMap({ $0 as? UISlider }).first else { return }
        slider.value = level
        slider.sendActions(for: .valueChanged)
    }

    func volume() -> Float { AVAudioSession.sharedInstance().outputVolume }
}
