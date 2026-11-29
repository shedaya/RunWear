import XCTest

/// Emulator QA walkthrough (STUDIO-QA-EMULATOR-1, Nov 29 2026).
///
/// Drives the real RunWear app on an iOS simulator the way a user
/// would: cold start, the location gate, onboarding, today's look,
/// Make It Me, the paywall — including its Privacy Policy and Terms of
/// Use links, the exact surface of the Guideline 3.1.2(c) rejection —
/// Settings/restore, and the guided-photo entry.
///
/// Every step attaches a kept screenshot to the result bundle; the CI
/// workflow exports them as the QA evidence. Steps are evidence-
/// gathering: a missing element is recorded in the step log and the
/// walk continues, so one broken surface cannot hide the state of the
/// others. The test fails only if the app itself is not running
/// foreground at the end.
final class WalkthroughUITests: XCTestCase {

    private var app: XCUIApplication!
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    override func setUpWithError() throws {
        continueAfterFailure = true
        app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(en)"]
        app.launch()
    }

    override func tearDownWithError() throws {
        app = nil
    }

    // MARK: - helpers

    private func snap(_ name: String) {
        let shot = app.screenshot()
        let attachment = XCTAttachment(screenshot: shot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func log(_ message: String) {
        NSLog("QA-WALK: %@", message)
    }

    @discardableResult
    private func tapButton(containing needle: String, timeout: TimeInterval = 6) -> Bool {
        let predicate = NSPredicate(format: "label CONTAINS[c] %@", needle)
        let button = app.buttons.matching(predicate).firstMatch
        if button.waitForExistence(timeout: timeout), button.isHittable {
            button.tap()
            log("tapped button containing '\(needle)'")
            return true
        }
        // Fall back to any element type (sheets often expose links).
        let any = app.descendants(matching: .any).matching(predicate).firstMatch
        if any.waitForExistence(timeout: 1), any.isHittable {
            any.tap()
            log("tapped element containing '\(needle)'")
            return true
        }
        log("MISS: no tappable element containing '\(needle)'")
        return false
    }

    private func exists(containing needle: String) -> Bool {
        let predicate = NSPredicate(format: "label CONTAINS[c] %@", needle)
        return app.descendants(matching: .any).matching(predicate).firstMatch.exists
    }

    private func handleSpringboardAlert(allow: Bool) {
        let alert = springboard.alerts.firstMatch
        guard alert.waitForExistence(timeout: 4) else { return }
        let label = allow ? "Allow While Using App" : "Don't Allow"
        let button = alert.buttons[label]
        if button.exists {
            button.tap()
            log("springboard alert: tapped '\(label)'")
        } else {
            log("springboard alert present but '\(label)' not found; buttons: \(alert.buttons.allElementsBoundByIndex.map { $0.label })")
        }
    }

    // MARK: - the walkthrough

    func testWalkthrough() throws {
        XCTAssertEqual(app.state, .runningForeground, "app must launch foreground")
        Thread.sleep(forTimeInterval: 4)
        snap("01-first-screen")

        // Onboarding, in the app's real order (OnboardingView):
        // welcome ("Get Started") -> preferences ("Make it yours",
        // "Continue") -> location ("Use My Location" fires the system
        // prompt; "Set a City Instead" is the alternate door) ->
        // first look ("See My Outfit"). Advance through whatever is
        // presented, screenshotting each step; stop when today's
        // content (a temperature) is on screen.
        let advanceLabels = ["Get Started", "Use My Location", "Continue",
                             "See My Outfit", "Next", "Skip", "Done"]
        for step in 0..<10 {
            if exists(containing: "°") { break }
            snap(String(format: "02-onboarding-step-%02d", step))
            var advanced = false
            for label in advanceLabels {
                if exists(containing: label) {
                    if tapButton(containing: label, timeout: 2) {
                        advanced = true
                        if label == "Use My Location" {
                            handleSpringboardAlert(allow: true)
                        }
                        break
                    }
                }
            }
            if !advanced {
                log("onboarding: no advance control found at step \(step)")
                break
            }
            Thread.sleep(forTimeInterval: 3)
        }
        snap("03-after-onboarding")

        // Today's look. Run 3 evidence: after a granted location the
        // app sat on "Getting your first recommendation..." past the
        // old 45 s window, so the home screen (and with it Settings /
        // Make It Me) never appeared. Wait up to 150 s, screenshotting
        // every ~30 s, so the report can state an exact bound on the
        // first-look wait either way.
        var waited: TimeInterval = 0
        var waitShots = 0
        while waited < 150, !exists(containing: "°") {
            Thread.sleep(forTimeInterval: 3)
            waited += 3
            if Int(waited) % 30 == 0 {
                waitShots += 1
                log("still waiting for first look at \(waited)s; spinner=\(exists(containing: "Getting your first recommendation"))")
                snap("05-today-look-wait-\(waitShots)")
            }
        }
        log("today content degree-sign visible: \(exists(containing: "°")) after \(waited)s")
        snap("05-today-look")
        app.swipeUp()
        Thread.sleep(forTimeInterval: 1)
        snap("06-today-scrolled-1")
        app.swipeUp()
        Thread.sleep(forTimeInterval: 1)
        snap("07-today-scrolled-2")
        app.swipeDown()
        app.swipeDown()
        Thread.sleep(forTimeInterval: 1)

        // Settings + restore surface.
        var settingsOpened = false
        for label in ["Settings", "gearshape", "Preferences"] {
            if tapButton(containing: label, timeout: 2) { settingsOpened = true; break }
        }
        if settingsOpened {
            Thread.sleep(forTimeInterval: 2)
            snap("08-settings")
            log("settings restore present: \(exists(containing: "Restore"))")
            log("settings premium present: \(exists(containing: "Premium"))")
            app.swipeUp()
            Thread.sleep(forTimeInterval: 1)
            snap("09-settings-scrolled")
            // Close the sheet/modal.
            if !tapButton(containing: "Done", timeout: 2) {
                app.swipeDown(velocity: .fast)
            }
            Thread.sleep(forTimeInterval: 1)
        } else {
            log("settings entry not found")
            snap("08-settings-missing")
        }

        // Make It Me / paywall.
        if tapButton(containing: "Make It Me", timeout: 5) {
            Thread.sleep(forTimeInterval: 3)
            snap("10-makeitme-first-surface")
            if exists(containing: "Premium") || exists(containing: "Subscribe") || exists(containing: "per year") {
                log("paywall presented from Make It Me")
                snap("11-paywall")

                // Guideline 3.1.2(c): both legal links, opened on camera.
                if tapButton(containing: "Privacy Policy", timeout: 3) {
                    Thread.sleep(forTimeInterval: 5)
                    snap("12-privacy-policy-opened")
                    if !tapButton(containing: "Done", timeout: 2) {
                        app.swipeDown(velocity: .fast)
                    }
                    Thread.sleep(forTimeInterval: 2)
                } else {
                    log("DEFECT: Privacy Policy link NOT FOUND on paywall")
                }
                if tapButton(containing: "Terms of Use", timeout: 3) {
                    Thread.sleep(forTimeInterval: 5)
                    snap("13-terms-of-use-opened")
                    if !tapButton(containing: "Done", timeout: 2) {
                        app.swipeDown(velocity: .fast)
                    }
                    Thread.sleep(forTimeInterval: 2)
                } else {
                    log("DEFECT: Terms of Use link NOT FOUND on paywall")
                }
                log("paywall restore present: \(exists(containing: "Restore"))")
                // Dismiss the paywall.
                let close = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] %@", "Close")).firstMatch
                if close.exists, close.isHittable {
                    close.tap()
                } else {
                    app.swipeDown(velocity: .fast)
                }
                Thread.sleep(forTimeInterval: 2)
                snap("14-after-paywall-dismiss")
                // Re-enter Make It Me proper if the paywall gated it.
                tapButton(containing: "Make It Me", timeout: 3)
                Thread.sleep(forTimeInterval: 2)
                snap("15-makeitme-after-paywall")
            }

            // Guided photo entry.
            var guided = false
            for label in ["Take a Photo", "Take Photo", "Add Your Photo", "Guided", "Use Camera"] {
                if exists(containing: label) {
                    guided = tapButton(containing: label, timeout: 2)
                    if guided { break }
                }
            }
            if guided {
                Thread.sleep(forTimeInterval: 2)
                snap("16-guided-photo-entry")
                // Camera permission: deny so the walkthrough stays read-only.
                handleSpringboardAlert(allow: false)
                Thread.sleep(forTimeInterval: 1)
                snap("17-guided-photo-after-deny")
            } else {
                log("guided photo entry not reached in this pass")
                snap("16-guided-photo-not-reached")
            }
        } else {
            log("Make It Me entry not found on today screen")
            snap("10-makeitme-missing")
        }

        XCTAssertEqual(app.state, .runningForeground, "app must still be foreground at walkthrough end")
    }
}
