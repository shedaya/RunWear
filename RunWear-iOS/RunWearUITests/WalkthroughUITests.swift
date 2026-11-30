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
///
/// RW-EMU-1 RE-WALK (Nov 30, 2026): the first-look step is the Phase-1
/// gate for the first-look fix. The simulator grants location
/// permission but its one-shot fix fails, so the first-look step MUST
/// show the new failure form (the honest location line + "Try Again"
/// + "Enter a city instead"), and the city door MUST complete to a
/// first look. The gate HARD-FAILS (XCTFail) if the form or either
/// door is missing, or if no first look follows the city pick.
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

    // MARK: RW-EMU-1 gate helpers

    /// The failure form's honest location line — one of the two
    /// bucket lines. (The loading state's "Taking too long? Enter a
    /// city instead" escape is NOT the form; only these lines are.)
    private func failureFormSeen() -> Bool {
        exists(containing: "couldn't find your location")
            || exists(containing: "didn't answer")
            || exists(containing: "couldn’t find your location")
            || exists(containing: "didn’t answer")
    }

    private func existsExactButton(_ label: String) -> Bool {
        app.buttons[label].exists
    }

    @discardableResult
    private func tapExactButton(_ label: String, timeout: TimeInterval = 6) -> Bool {
        let button = app.buttons[label]
        if button.waitForExistence(timeout: timeout), button.isHittable {
            button.tap()
            log("tapped exact button '\(label)'")
            return true
        }
        log("MISS: no tappable exact button '\(label)' (exists=\(button.exists))")
        return false
    }

    /// Poll (3 s steps) until `condition` holds or `timeout` elapses.
    private func poll(timeout: TimeInterval, _ condition: () -> Bool) -> Bool {
        var waited: TimeInterval = 0
        while waited < timeout {
            if condition() { return true }
            Thread.sleep(forTimeInterval: 3)
            waited += 3
        }
        return condition()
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

        // RW-EMU-1 gate, step 1: the location-failure form. The
        // simulator's one-shot fix fails (diagnosis: error ~17 s after
        // the request; the fix's own first-fix deadline is ~20 s), so
        // poll up to ~90 s — no fixed sleep. Interval shots + state
        // logs at ~30 s marks record what the step is actually
        // showing while it waits (run 1 sat on the weather step
        // because the workflow had set a simulator location that
        // CoreLocation delivered; the workflow no longer sets one).
        var formWaited: TimeInterval = 0
        var formSeen = failureFormSeen()
        while !formSeen && formWaited < 90 {
            Thread.sleep(forTimeInterval: 5)
            formWaited += 5
            formSeen = failureFormSeen()
            if Int(formWaited) % 30 == 0 {
                log("RW-EMU-1: failure form absent at \(formWaited)s; loading-weather=\(exists(containing: "Loading your weather")) weather-error=\(exists(containing: "Couldn't load your weather")) escape=\(exists(containing: "Taking too long"))")
                snap("04-failure-form-wait-\(Int(formWaited))")
            }
        }
        log("RW-EMU-1: failure form seen: \(formSeen) after \(formWaited)s")
        snap("04-location-failure-form")
        guard formSeen else {
            XCTFail("RW-EMU-1 GATE FAIL: location-failure form never appeared within 90 s of the first-look step (see 04-location-failure-form)")
            return
        }
        // Both doors must be reachable: "Try Again" and the exact
        // "Enter a city instead" button (not the loading escape,
        // whose label merely contains that phrase).
        let retryOK = existsExactButton("Try Again") || exists(containing: "Try Again")
        let cityOK = existsExactButton("Enter a city instead")
        log("RW-EMU-1: doors tryAgain=\(retryOK) enterCity=\(cityOK)")
        guard retryOK, cityOK else {
            XCTFail("RW-EMU-1 GATE FAIL: failure form missing a door (tryAgain=\(retryOK), enterCity=\(cityOK))")
            return
        }

        // RW-EMU-1 gate, step 2: the city door completes to a first
        // look. Tap it -> LocationPickerSheet -> search -> select.
        guard tapExactButton("Enter a city instead", timeout: 6) else {
            XCTFail("RW-EMU-1 GATE FAIL: could not tap 'Enter a city instead'")
            return
        }
        Thread.sleep(forTimeInterval: 2)
        snap("04b-manual-picker")
        let searchField = app.textFields["Search a place"].exists
            ? app.textFields["Search a place"] : app.textFields.firstMatch
        guard searchField.waitForExistence(timeout: 10) else {
            XCTFail("RW-EMU-1 GATE FAIL: LocationPickerSheet search field did not appear")
            return
        }
        searchField.tap()
        searchField.typeText("New York")
        log("RW-EMU-1: typed 'New York' into picker search")
        Thread.sleep(forTimeInterval: 1)
        snap("04c-picker-typed")

        // Poll for the result row (a button whose label carries the
        // city name; the search field is not a button, so it cannot
        // be mistaken for the row).
        let resultPredicate = NSPredicate(format: "label CONTAINS[c] %@", "New York")
        let resultButton = app.buttons.matching(resultPredicate).firstMatch
        let resultSeen = resultButton.waitForExistence(timeout: 45)
        log("RW-EMU-1: search result button found: \(resultSeen)")
        snap("04d-picker-results")
        guard resultSeen else {
            XCTFail("RW-EMU-1 GATE FAIL: no 'New York' search result within 45 s")
            return
        }
        // The row may sit under the keyboard; a coordinate tap at its
        // centre is the reliable route if it is not hittable.
        if resultButton.isHittable {
            resultButton.tap()
        } else {
            resultButton.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        }
        log("RW-EMU-1: tapped 'New York' result row")

        // Poll up to ~90 s for the first look (the walk's existing
        // success marker: a temperature's degree sign). Interval
        // shots + state logs record the post-pick trajectory (round
        // 5 ended on the preview's weather-unreachable line — the
        // state must be named, not just timed out).
        var pickWaited: TimeInterval = 0
        var firstLookSeen = exists(containing: "°")
        while !firstLookSeen && pickWaited < 90 {
            Thread.sleep(forTimeInterval: 5)
            pickWaited += 5
            firstLookSeen = exists(containing: "°")
            if Int(pickWaited) % 30 == 0 {
                log("RW-EMU-1: first look absent at \(pickWaited)s after city pick; weather-unreachable=\(exists(containing: "weather service couldn't be reached")) loading-weather=\(exists(containing: "Loading your weather"))")
                snap("05-today-look-wait-\(Int(pickWaited))")
            }
        }
        log("RW-EMU-1: first look after city pick seen: \(firstLookSeen) after \(pickWaited)s")
        snap("05-today-look")
        guard firstLookSeen else {
            XCTFail("RW-EMU-1 GATE FAIL: no first look rendered within 90 s after the city pick (see 05-today-look)")
            return
        }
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
