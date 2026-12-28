import XCTest

/// Parcourt l'appli comme un utilisateur, sur un faux serveur (iphone/tests/server.py), et prend des captures.
final class ParcoursTests: XCTestCase {
    let app = XCUIApplication()

    override func setUp() {
        continueAfterFailure = true
        XCUIDevice.shared.orientation = .portrait
        app.launchEnvironment["SAMOTH_TEST_REWRITE"] = ProcessInfo.processInfo.environment["SYNC_REWRITE"] ?? ""
    }

    func shot(_ name: String) {
        let a = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        a.name = name
        a.lifetime = .keepAlways
        add(a)
    }

    func label(_ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@ OR label BEGINSWITH %@", text, text)).firstMatch
    }

    @discardableResult
    func tap(_ text: String, wait: Double = 12) -> Bool {
        let e = label(text)
        guard e.waitForExistence(timeout: wait) else { XCTFail("introuvable : \(text)"); shot("ECHEC \(text)"); return false }
        e.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        return true
    }

    func pause(_ s: Double) { Thread.sleep(forTimeInterval: s) }

    func at(_ x: Double, _ y: Double) -> XCUICoordinate { app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: y)) }

    func test1Parcours() {
        app.launch()
        pause(4)
        shot("01 connexion")
        // Saisie réelle des identifiants
        let fields = app.descendants(matching: .any).matching(NSPredicate(format: "elementType == 49 OR elementType == 50 OR elementType == 52"))
        for (i, v) in ["http://127.0.0.1:8899", "demo", "demo"].enumerated() where i < fields.count {
            fields.element(boundBy: i).tap(); pause(1)
            app.typeText(v)
        }
        XCTAssertGreaterThanOrEqual(fields.count, 3, "champs de saisie")
        shot("02 saisie")
        app.typeText("\n"); pause(1)
        tap("Se connecter")
        XCTAssertTrue(label("Accueil").waitForExistence(timeout: 40), "accueil affiché")
        pause(8)
        shot("03 accueil")
        for i in 0..<3 { app.swipeUp(); pause(1.5); shot("04 accueil bas \(i)") }
        for t in ["Films", "Séries", "TV", "Guide"] { tap(t); pause(4); shot("05 \(t)") }
        at(0.93, 0.085).tap(); pause(3); shot("06 réglages")
    }

    /// La « TV » a laissé Interstellar à 20 s : l'iPhone doit le proposer, le reprendre, puis renvoyer sa position.
    func test2SynchroEtFilm() {
        app.launch()
        XCTAssertTrue(label("Accueil").waitForExistence(timeout: 40))
        pause(6)
        for _ in 0..<5 where !label("Reprendre la lecture").exists { app.swipeUp(); pause(1) }
        XCTAssertTrue(label("Reprendre la lecture").exists, "la reprise venue de la TV est affichée")
        shot("10 reprise venue de la TV")
        tap("Interstellar"); pause(4); shot("11 fiche ou reprise")
        if label("Reprendre").waitForExistence(timeout: 3) { tap("Reprendre"); pause(2) }
        shot("12 choix")
        if label("Reprendre à").exists { tap("Reprendre à") }
        pause(8); shot("13 lecture film")
        at(0.5, 0.45).tap(); pause(1); shot("14 commandes")
        if label("Audio").exists { tap("Audio"); pause(2); shot("15 pistes audio") }
        at(0.2, 0.45).tap(); pause(1)
        pause(10)
        XCUIDevice.shared.press(.home); pause(6)
        app.activate(); pause(3); shot("16 retour dans l'appli")
    }

    func test3Direct() {
        app.launch()
        XCTAssertTrue(label("Accueil").waitForExistence(timeout: 40))
        pause(4)
        tap("TV"); pause(3)
        for _ in 0..<4 where !label("TF1").exists { app.swipeUp(); pause(1) }
        tap("TF1"); pause(9); shot("20 direct")
        at(0.5, 0.45).tap(); pause(1); shot("21 direct commandes")
        at(0.08, 0.5).press(forDuration: 0.05, thenDragTo: at(0.08, 0.2)); pause(1); shot("22 luminosité")
    }

    func test4Serie() {
        app.launch()
        XCTAssertTrue(label("Accueil").waitForExistence(timeout: 40))
        tap("Séries"); pause(4)
        for _ in 0..<5 where !label("Lupin").exists { app.swipeUp(); pause(1) }
        tap("Lupin"); pause(5); shot("30 fiche série")
        at(0.01, 0.5).press(forDuration: 0.05, thenDragTo: at(0.8, 0.5)); pause(2); shot("31 retour par glissement")
    }
}
