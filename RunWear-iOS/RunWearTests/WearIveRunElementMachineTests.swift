import XCTest

/// Pins for WS-3 (RC-3, iOS) — the Wear I've Run element's ONE
/// state machine (`WearIveRunElementMachine`).
///
/// The machine is the only transition source for the element
/// (ABSENT / MINI / EXPANDED / CUE, where CUE is a timed
/// presentation of EXPANDED). This suite pins:
/// - the complete (state × event) transition matrix, including
///   every illegal transition as an explicit no-op;
/// - the effects of the moving transitions (the cue fires its
///   pulse + soft haptic exactly once per landing; a stale timer
///   can never fire into a state that has moved on);
/// - interruptions: trash mid-cue, an async location landing
///   mid-cue (no movement, timer untouched), touch-during-cue;
/// - the symmetric end-of-scroll rule that retires the pre-WS-3
///   iOS latch (arrival expands, departure collapses);
/// - the landing classifier that keeps asynchronous landings
///   (hero-only / weather-only settles) from ever reaching the
///   element (D-07's abolished drivers);
/// - control semantics in both resting states (one toggle whose
///   glyph flips, one trash — D-10), and the sheet-dimming seam
///   (D-11).
///
/// The pure types are dual-membered into the test target, so no
/// @testable import. Rendered facts the unit target cannot
/// compose are pinned against the sources of record and stated
/// as gaps in the gate report — there is no screenshot-test
/// target in this repo.
final class WearIveRunElementMachineTests: XCTestCase {

    // MARK: - Fixtures

    private func entry(
        items: [String] = ["Tee", "Shorts"],
        hero: String = "hero-1",
        feels: Double = 41
    ) -> WearIveRunEntry {
        WearIveRunEntry(
            dayStart: Date(timeIntervalSince1970: 1_762_560_000),
            placeName: "New York",
            feelsLikeF: feels,
            actualF: feels - 3,
            condition: "Cloudy",
            itemNames: items,
            itemKeys: items.map { $0.lowercased() },
            heroImageReference: hero
        )
    }

    private let allEvents: [WearIveRunElementEvent] = [
        .entryCreated, .userCausedUpdate, .entryAlreadyPresent,
        .cueTimedOut, .tapMiniBarBody, .tapToggleControl, .tapTrash,
        .scrolledToEnd, .scrolledAwayFromEnd, .dayRollover,
        .asyncLanding(.outfit), .asyncLanding(.weather),
        .asyncLanding(.location), .asyncLanding(.heroImage),
        .asyncLanding(.unitRerender), .asyncLanding(.foregrounding)
    ]

    // MARK: - The complete transition matrix

    /// The expected next state for every (state, event) pair.
    /// Anything not listed as moving in §1.2's driver table is a
    /// no-op: the state below is the state the pair STARTS in.
    private func expectedState(
        from state: WearIveRunElementState,
        after event: WearIveRunElementEvent
    ) -> WearIveRunElementState {
        switch (state, event) {
        case (.absent, .entryCreated): return .cue
        case (.absent, .entryAlreadyPresent): return .mini
        // RW-135 §7.4 RE-PIN (Nov 7, 2026, Direction A): a
        // user-caused update is no longer a driver — it moves
        // nothing in any state (the creation cue is the only
        // pulse; a changed settle cross-fades the line). The
        // pre-ruling rows ((.mini/.expanded, .userCausedUpdate)
        // → .cue) are superseded and fall to the default.
        case (.cue, .cueTimedOut): return .mini
        case (.mini, .tapMiniBarBody), (.cue, .tapMiniBarBody): return .expanded
        // GEN-5 (FA-33): a body tap in EXPANDED collapses to mini.
        case (.expanded, .tapMiniBarBody): return .mini
        case (.mini, .tapToggleControl): return .expanded
        case (.expanded, .tapToggleControl), (.cue, .tapToggleControl): return .mini
        case (.mini, .scrolledToEnd): return .expanded
        case (.expanded, .scrolledAwayFromEnd): return .mini
        case (.mini, .tapTrash), (.expanded, .tapTrash), (.cue, .tapTrash): return .absent
        case (.mini, .dayRollover), (.expanded, .dayRollover), (.cue, .dayRollover): return .absent
        default: return state
        }
    }

    func testCompleteTransitionMatrix() {
        let states: [WearIveRunElementState] = [.absent, .mini, .expanded, .cue]
        for state in states {
            for event in allEvents {
                var machine = WearIveRunElementMachine(state: state)
                machine.send(event)
                XCTAssertEqual(
                    machine.state,
                    expectedState(from: state, after: event),
                    "\(state) + \(event)"
                )
            }
        }
    }

    /// The moving transitions' effects — and every other pair in
    /// the matrix fires NO effect at all (illegal transitions are
    /// silent, and async landings are silent in every state).
    func testEffectsMatrix() {
        let effectful: [String: [WearIveRunElementEffect]] = [
            "absent|entryCreated": [.fireCuePulseAndSoftHaptic, .startCueTimer],
            // RW-135 §7.4 RE-PIN: userCausedUpdate fires NO
            // effects in any state (no pulse, no timer) — its
            // pre-ruling entries are removed, so the matrix's
            // default (no effects) is the expectation.
            "cue|tapMiniBarBody": [.cancelCueTimer],
            "cue|tapToggleControl": [.cancelCueTimer],
            "mini|tapTrash": [.deleteTodaysEntry, .fireTrashHaptic],
            "expanded|tapTrash": [.deleteTodaysEntry, .fireTrashHaptic],
            "cue|tapTrash": [.cancelCueTimer, .deleteTodaysEntry, .fireTrashHaptic],
            "cue|dayRollover": [.cancelCueTimer]
        ]
        func key(_ state: WearIveRunElementState, _ event: WearIveRunElementEvent) -> String {
            switch event {
            case .entryCreated: return "\(state)|entryCreated"
            case .userCausedUpdate: return "\(state)|userCausedUpdate"
            case .tapMiniBarBody: return "\(state)|tapMiniBarBody"
            case .tapToggleControl: return "\(state)|tapToggleControl"
            case .tapTrash: return "\(state)|tapTrash"
            case .dayRollover: return "\(state)|dayRollover"
            default: return "\(state)|other"
            }
        }
        let states: [WearIveRunElementState] = [.absent, .mini, .expanded, .cue]
        for state in states {
            for event in allEvents {
                var machine = WearIveRunElementMachine(state: state)
                let effects = machine.send(event)
                XCTAssertEqual(
                    effects,
                    effectful[key(state, event)] ?? [],
                    "\(state) + \(event) effects"
                )
            }
        }
    }

    // MARK: - Timing & motion constants (§1.2)

    func testCueConstantsAreTheSpecValues() {
        XCTAssertEqual(WearIveRunElementMachine.cueDurationSeconds, 3.0)
        XCTAssertEqual(WearIveRunElementMachine.cuePulseDurationSeconds, 0.9)
        // RW-135 spec §4.1 RE-PIN: the creation cue's peak
        // scale is 1.018 (supersedes the interim 1.03).
        XCTAssertEqual(WearIveRunElementMachine.cuePulseScale, 1.018)
        XCTAssertEqual(WearIveRunElementMachine.cueRisePoints, 12)
        XCTAssertEqual(WearIveRunElementMachine.trashCollapseSeconds, 0.25)
    }

    // MARK: - The cue fires exactly once per landing

    func testCueFiresExactlyOncePerLanding() {
        var machine = WearIveRunElementMachine()
        var pulseCount = 0
        func count(_ effects: [WearIveRunElementEffect]) {
            pulseCount += effects.filter { $0 == .fireCuePulseAndSoftHaptic }.count
        }
        // Landing 1: creation.
        count(machine.send(.entryCreated))
        XCTAssertEqual(pulseCount, 1)
        XCTAssertEqual(machine.state, .cue)
        // The same landing's async echoes are not new landings:
        // no movement, no second pulse.
        for kind in [WearIveRunAsyncLanding.outfit, .weather, .location, .heroImage] {
            count(machine.send(.asyncLanding(kind)))
            XCTAssertEqual(machine.state, .cue)
        }
        XCTAssertEqual(pulseCount, 1)
        // RW-135 §7.4 RE-PIN (Direction A): a user-caused update
        // DURING the cue is not a driver — no timer restart, no
        // state change, no pulse. (Pre-ruling: it restarted the
        // timer; from MINI it fired a second cue + pulse.)
        let restart = machine.send(.userCausedUpdate)
        XCTAssertEqual(restart, [])
        XCTAssertEqual(machine.state, .cue)
        XCTAssertEqual(pulseCount, 1)
        // Timeout → MINI. A user-caused update from MINI is
        // likewise inert: the creation cue remains the ONLY
        // pulse in the system (§7.1).
        count(machine.send(.cueTimedOut))
        XCTAssertEqual(machine.state, .mini)
        count(machine.send(.userCausedUpdate))
        XCTAssertEqual(pulseCount, 1)
        XCTAssertEqual(machine.state, .mini)
    }

    // MARK: - Interruptions

    func testTrashMidCue() {
        var machine = WearIveRunElementMachine()
        machine.send(.entryCreated)
        XCTAssertEqual(machine.state, .cue)
        let effects = machine.send(.tapTrash)
        XCTAssertEqual(machine.state, .absent)
        XCTAssertTrue(effects.contains(.cancelCueTimer))
        XCTAssertTrue(effects.contains(.deleteTodaysEntry))
        XCTAssertTrue(effects.contains(.fireTrashHaptic))
        // The cue timer that was pending when the trash landed
        // can never fire the element back into existence.
        XCTAssertEqual(machine.send(.cueTimedOut), [])
        XCTAssertEqual(machine.state, .absent)
        // And a later generation re-creates the entry and cues
        // again — trash is not a mute.
        XCTAssertEqual(
            machine.send(.entryCreated),
            [.fireCuePulseAndSoftHaptic, .startCueTimer]
        )
        XCTAssertEqual(machine.state, .cue)
    }

    func testLocationLandingMidCueDoesNotMoveOrRestart() {
        var machine = WearIveRunElementMachine()
        machine.send(.entryCreated)
        // An async location landing resolving mid-cue: no state
        // change, no effects — in particular NO timer restart
        // (a restart would extend the cue past its 3.0 s).
        XCTAssertEqual(machine.send(.asyncLanding(.location)), [])
        XCTAssertEqual(machine.state, .cue)
        // The original timer still owns the collapse.
        machine.send(.cueTimedOut)
        XCTAssertEqual(machine.state, .mini)
    }

    func testAsyncLandingsNeverMoveAnyState() {
        for state in [WearIveRunElementState.absent, .mini, .expanded, .cue] {
            for kind in [WearIveRunAsyncLanding.outfit, .weather, .location,
                         .heroImage, .unitRerender, .foregrounding] {
                var machine = WearIveRunElementMachine(state: state)
                XCTAssertEqual(machine.send(.asyncLanding(kind)), [], "\(state)/\(kind)")
                XCTAssertEqual(machine.state, state, "\(state)/\(kind)")
            }
        }
    }

    func testTouchDuringCueCancelsTimerAndObeysTouch() {
        var machine = WearIveRunElementMachine()
        machine.send(.entryCreated)
        // Body tap during the cue: expand, timer cancelled.
        XCTAssertEqual(machine.send(.tapMiniBarBody), [.cancelCueTimer])
        XCTAssertEqual(machine.state, .expanded)
        // The cancelled timer's late fire is an illegal
        // transition in EXPANDED: a no-op, not a collapse.
        XCTAssertEqual(machine.send(.cueTimedOut), [])
        XCTAssertEqual(machine.state, .expanded)
    }

    // MARK: - Symmetric end-of-scroll (the retired latch)

    func testEndOfScrollExpandsAndDepartureCollapses() {
        var machine = WearIveRunElementMachine(state: .mini)
        machine.send(.scrolledToEnd)
        XCTAssertEqual(machine.state, .expanded)
        // Arrival while already expanded: stays (no churn).
        XCTAssertEqual(machine.send(.scrolledToEnd), [])
        XCTAssertEqual(machine.state, .expanded)
        // Departure collapses — the counterpart the latch lacked.
        machine.send(.scrolledAwayFromEnd)
        XCTAssertEqual(machine.state, .mini)
        // Departure in MINI is a no-op; repeated cycles are
        // stable, with no oscillation residue.
        XCTAssertEqual(machine.send(.scrolledAwayFromEnd), [])
        for _ in 0..<3 {
            machine.send(.scrolledToEnd)
            XCTAssertEqual(machine.state, .expanded)
            machine.send(.scrolledAwayFromEnd)
            XCTAssertEqual(machine.state, .mini)
        }
    }

    func testScrollDoesNotDisturbCue() {
        var machine = WearIveRunElementMachine()
        machine.send(.entryCreated)
        XCTAssertEqual(machine.send(.scrolledToEnd), [])
        XCTAssertEqual(machine.state, .cue)
        XCTAssertEqual(machine.send(.scrolledAwayFromEnd), [])
        XCTAssertEqual(machine.state, .cue)
    }

    // MARK: - Controls in both states (D-10)

    func testToggleControlInBothStates() {
        var machine = WearIveRunElementMachine(state: .mini)
        XCTAssertTrue(machine.toggleIsExpand, "MINI shows the expand glyph")
        machine.send(.tapToggleControl)
        XCTAssertEqual(machine.state, .expanded)
        XCTAssertFalse(machine.toggleIsExpand, "EXPANDED shows the collapse glyph")
        machine.send(.tapToggleControl)
        XCTAssertEqual(machine.state, .mini)
        XCTAssertTrue(machine.toggleIsExpand)
    }

    // GEN-5 supersession (FA-33): a body tap in EXPANDED now
    // collapses the element to mini — the test's second half
    // asserts the new driver.
    func testBodyTapExpandsMiniOnly() {
        var machine = WearIveRunElementMachine(state: .mini)
        machine.send(.tapMiniBarBody)
        XCTAssertEqual(machine.state, .expanded)
        // A body tap in EXPANDED collapses to mini (FA-33).
        XCTAssertEqual(machine.send(.tapMiniBarBody), [])
        XCTAssertEqual(machine.state, .mini)
    }

    func testTrashInBothRestingStates() {
        for state in [WearIveRunElementState.mini, .expanded] {
            var machine = WearIveRunElementMachine(state: state)
            let effects = machine.send(.tapTrash)
            XCTAssertEqual(machine.state, .absent, "\(state)")
            XCTAssertEqual(effects, [.deleteTodaysEntry, .fireTrashHaptic], "\(state)")
            XCTAssertFalse(machine.isPresent)
        }
    }

    func testExpandCollapseAndScrollAreSilent() {
        // §1.7: nothing outside the cue and trash makes a sound
        // on this surface — expand, collapse, and scrolling carry
        // no haptic effect in any state.
        let silentEvents: [WearIveRunElementEvent] = [
            .tapMiniBarBody, .tapToggleControl, .scrolledToEnd, .scrolledAwayFromEnd
        ]
        for state in [WearIveRunElementState.mini, .expanded, .cue] {
            for event in silentEvents {
                var machine = WearIveRunElementMachine(state: state)
                let effects = machine.send(event)
                XCTAssertFalse(effects.contains(.fireCuePulseAndSoftHaptic), "\(state)/\(event)")
                XCTAssertFalse(effects.contains(.fireTrashHaptic), "\(state)/\(event)")
            }
        }
    }

    // MARK: - Day rollover

    func testDayRolloverAbsentsUntilFirstGeneration() {
        for state in [WearIveRunElementState.mini, .expanded, .cue] {
            var machine = WearIveRunElementMachine(state: state)
            machine.send(.dayRollover)
            XCTAssertEqual(machine.state, .absent, "\(state)")
            // Nothing but a creation (or the on-disk
            // reconciliation) may present the element again.
            XCTAssertEqual(machine.send(.scrolledToEnd), [])
            XCTAssertEqual(machine.state, .absent)
            machine.send(.entryCreated)
            XCTAssertEqual(machine.state, .cue)
        }
    }

    func testEntryAlreadyPresentReconcilesToMiniSilently() {
        var machine = WearIveRunElementMachine()
        XCTAssertEqual(machine.send(.entryAlreadyPresent), [])
        XCTAssertEqual(machine.state, .mini)
        // It is ABSENT-only: it never demotes a live presentation.
        var expanded = WearIveRunElementMachine(state: .expanded)
        XCTAssertEqual(expanded.send(.entryAlreadyPresent), [])
        XCTAssertEqual(expanded.state, .expanded)
    }

    // MARK: - Landing classification (abolished drivers, at the source)

    func testLandingClassifier() {
        let base = entry()
        XCTAssertEqual(
            WearIveRunLandingClassifier.classify(existing: nil, incoming: base),
            .created
        )
        XCTAssertEqual(
            WearIveRunLandingClassifier.classify(existing: base, incoming: base),
            .identical
        )
        // Hero-only settle: an async landing wearing the entry's
        // clothes — recorded by the store, never a cue.
        XCTAssertEqual(
            WearIveRunLandingClassifier.classify(
                existing: base, incoming: entry(hero: "hero-2")),
            .silentUpdate
        )
        // Weather-only settle (same kit): likewise silent.
        XCTAssertEqual(
            WearIveRunLandingClassifier.classify(
                existing: base, incoming: entry(feels: 55)),
            .silentUpdate
        )
        // A kit change classifies distinctly (the record can say
        // so) — GEN-5 treats it as a silent landing downstream
        // (C-7: garments are never narration subjects).
        XCTAssertEqual(
            WearIveRunLandingClassifier.classify(
                existing: base, incoming: entry(items: ["Long Sleeve", "Tights"])),
            .kitUpdated
        )
    }

    /// The collection model's cue counter follows the classifier:
    /// creation bumps it; identical, hero/weather-only, and
    /// (GEN-5) kit-only settles do not — and a silent settle does
    /// NOT flip the narration to "Update to" (GEN-5 C-7: the
    /// payload is the place or moment that changed, never the
    /// entry's first kit item as WS-4 carried it).
    @MainActor
    func testCollectionModelCueSemantics() {
        let defaults = UserDefaults(suiteName: "ws3-tests-\(UUID().uuidString)")!
        let model = WearIveRunCollectionModel(
            store: WearIveRunStore(defaults: defaults)
        )
        let base = entry()
        model.recordSettled(base)
        XCTAssertEqual(model.cueCount, 1)
        XCTAssertFalse(model.todaysEntryWasUpdated)
        // Identical settle: nothing.
        model.recordSettled(base)
        XCTAssertEqual(model.cueCount, 1)
        // Hero-only settle: recorded, but no cue, no narration flip.
        let heroChanged = entry(hero: "hero-2")
        model.recordSettled(heroChanged)
        XCTAssertEqual(model.cueCount, 1)
        XCTAssertFalse(model.todaysEntryWasUpdated)
        XCTAssertEqual(model.entries.first?.heroImageReference, "hero-2")
        // Kit change: GEN-5 (RW-28, C-7) SUPERSEDES the WS-4
        // kit cue — the narration names place and time only,
        // never a garment, so a kit-only settle is SILENT: the
        // new kit is recorded, but no cue fires and the
        // narration it found is preserved untouched.
        model.recordSettled(entry(items: ["Long Sleeve", "Tights"], hero: "hero-2"))
        XCTAssertEqual(model.cueCount, 1)
        XCTAssertFalse(model.todaysEntryWasUpdated)
        XCTAssertEqual(model.entries.first?.itemNames, ["Long Sleeve", "Tights"],
                       "the kit change itself is still recorded")
        XCTAssertEqual(
            WearIveRunMiniBarModel.state(
                todaysEntry: model.entries.first, moment: .now,
                wasUpdatedThisSession: model.todaysEntryWasUpdated
            ),
            // RW-135 spec §9.1 RE-PIN: the creation form is
            // "Updated to {place}" — a kit-only settle leaves
            // that standing narration untouched (GEN-5 C-7).
            .updated(payload: .placeAtMoment("New York", .now))
        )
        // Trash deletes the entry the machine absented.
        model.removeToday(placeName: "New York", today: base.dayStart)
        XCTAssertTrue(model.entries.isEmpty)
    }

    // MARK: - Dimming seam (D-11)

    func testDimmingWithTheBackdrop() {
        XCTAssertEqual(WearIveRunElementDimming.opacity(sheetPresented: false), 1.0)
        XCTAssertLessThan(WearIveRunElementDimming.opacity(sheetPresented: true), 1.0)
        XCTAssertEqual(
            WearIveRunElementDimming.opacity(sheetPresented: true),
            WearIveRunElementDimming.sheetPresentedOpacity
        )
        XCTAssertTrue(WearIveRunElementDimming.isInteractive(sheetPresented: false))
        XCTAssertFalse(WearIveRunElementDimming.isInteractive(sheetPresented: true))
    }

    // MARK: - Background policy over machine states

    func testBackgroundPolicyOverMachineStates() {
        XCTAssertEqual(
            WearIveRunBackgroundPolicy.style(for: .mini, isDark: false),
            .translucentMaterial(sheetOpacity: 0.85)
        )
        XCTAssertEqual(
            WearIveRunBackgroundPolicy.style(for: .mini, isDark: true),
            .translucentMaterial(sheetOpacity: 0.82)
        )
        for state in [WearIveRunElementState.expanded, .cue] {
            XCTAssertEqual(
                WearIveRunBackgroundPolicy.style(for: state, isDark: false),
                .opaqueSheet, "\(state)"
            )
            XCTAssertEqual(
                WearIveRunBackgroundPolicy.style(for: state, isDark: true),
                .opaqueSheet, "\(state)"
            )
        }
    }

    // MARK: - Source pins (view-layer wiring)

    private func sourceFile(_ relativePath: String) throws -> String {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .appendingPathComponent(relativePath)
        guard let text = try? String(contentsOf: url, encoding: .utf8) else {
            throw XCTSkip("source of record unreachable at \(relativePath)")
        }
        return text
    }

    func testViewIsDrivenByTheMachine_sourcePin() throws {
        let view = try sourceFile("../RunWear/Views/WearIveRunMiniBar.swift")
        // RE-PINNED for RW-152 §1 (Nov 9, 2026; supersedes the
        // RW-135 §3/§4.4 re-pin that stood here): the handoff
        // fade and the page glide are REMOVED with the two-
        // surface split — the view's driver is now the one
        // `expansionProgress` the overlay container owns, and
        // the dock's tap is the in-place expansion (onToggle in
        // the unified surface; onExpand in the retired mini bar).
        // The machine TYPE and its pure transition tests stand
        // (this file); RW-86's no-machine-in-the-view discipline
        // is unchanged.
        XCTAssertTrue(view.contains("expansionProgress"),
                      "RW-152 §1: the surface's two states are driven by the one expansion progress")
        // RW-TRAIN RE-PIN (2026-11-15): the onExpand form stood
        // on the retired standalone mini bar; the live unified
        // surface's tap callback is the one toggle (onToggle),
        // which summons the expanded state in place.
        XCTAssertTrue(view.contains("onToggle"),
                      "RW-152 §1: the dock's tap summons the expanded state in place")
        XCTAssertFalse(view.contains("handoffFade"),
                       "RW-152 §1: the scroll-position handoff is removed")
        XCTAssertFalse(view.contains("machine.send"),
                       "spec §3: no state machine drives the handoff")
        XCTAssertFalse(view.contains("endOfScrollCue"),
                       "the retired latch presentation must not reappear")
        // The cue haptic is the §1.7 SOFT impact on the machine's
        // nonce — not the old light impact on the raw cue counter;
        // the trash keeps its own light impact.
        XCTAssertTrue(view.contains(".sensoryFeedback(.impact(flexibility: .soft), trigger: cueHapticNonce)"))
        XCTAssertTrue(view.contains(".sensoryFeedback(.impact(weight: .light), trigger: trashHapticNonce)"))
        XCTAssertFalse(view.contains("trigger: cueCount)"),
                       "haptics must fire from machine effects, not the raw counter")
        // The cue pulse's length comes from the machine's
        // constant (the §4.1 pulse replaced the cue timer's
        // presentation role in the dock).
        XCTAssertTrue(view.contains("WearIveRunElementMachine.cuePulseDurationSeconds"))
        // D-11 dimming is consumed in the view.
        XCTAssertTrue(view.contains("WearIveRunElementDimming.opacity(sheetPresented: isDimmedBySheet)"))
    }

    func testExpandedThumbnailHasNoPlaceholder_sourcePin() throws {
        // D-12: the expanded form's thumbnail renders only once
        // decoded — the pre-WS-3 placeholder rectangle is gone.
        // RE-PINNED for RW-152 §1 (Nov 9, 2026; supersedes the
        // RW-135 §2.2 re-pin that stood here): the expanded
        // panel's ground is no longer the cardOnSheet footer
        // surface — it is the DOCK's own material (regularMaterial
        // + sheet tint at the expanded tintOpacity, progress 1),
        // because the panel is the dock surface's other state.
        // The D-12 rule is about the thumbnail SLOT, pinned here
        // at the slot itself: the undecodable branch paints
        // Color.clear, never a filled tile.
        let view = try sourceFile("../RunWear/Views/WearIveRunMiniBar.swift")
        // RW-TRAIN (2026-11-15): the struct-presence pin for the
        // retired standalone expanded panel is removed with that
        // dead view; the D-12 thumbnail-slot pins below stand —
        // the slot lives in the live promoted thumbnail / unified
        // surface in the same file.
        XCTAssertTrue(view.contains("Color.clear"),
                      "D-12: the thumbnail slot's undecodable branch paints clear, not a tile")
        // RE-PINNED for RW-169 §7E.3 (Nov 11, 2026; supersedes
        // the AsyncImage phase pin that stood here): the slot
        // is now the PROMOTED thumbnail — it loads the bound
        // reference itself and swaps only on a successful
        // decode (UIImage(data:) gate), holding the current
        // decoded image while a successor resolves, so the
        // decode gate the D-12 rule wants is stronger, not
        // weaker.
        XCTAssertTrue(view.contains("guard let data, let decoded = UIImage(data: data) else { return }"),
                      "RW-169 §7E.3: the promoted thumbnail is decode-gated — it swaps only on a successful decode")
    }

    func testHomeFeedsTheDimmingSeam_sourcePin() throws {
        let home = try sourceFile("../RunWear/Views/WeatherOutfitView.swift")
        XCTAssertTrue(home.contains("anyHomeSheetPresented"),
                      "home must compute the sheet-open seam")
        XCTAssertTrue(home.contains("isDimmedBySheet: anyHomeSheetPresented"),
                      "the dock must consume the seam for dimming (WS-5 owns the sheets)")
    }
}

// MARK: - W-15 regression + morph pins (GEN-2 lane I1, 2026-11-04)
//
// W-15: "Wear I've Run" never surfaced on iOS. The mechanism
// these tests pin against regression, in plain language:
// home appears MID-FETCH — the view model publishes weather
// and a recommendation before its reverse geocode returns —
// so the only recording triggers the home view had (appear,
// item change) always fired while the place was still the
// placeholder label "Loading...". The day's entry was filed
// under that non-place (or, where an earlier session had left
// a real entry, under its own place), and the dock then
// looked today's entry up BY THE VIEWED PLACE — a lookup no
// placeholder-filed entry can ever match, and no entry at a
// different place can match either. Result: the state stayed
// .preAdd, the dock was never composed, and the element's
// state machine sat in ABSENT downstream of a lookup that
// could not succeed. Android records from an effect keyed on
// (outfit, weather, locationName, heroImageUrl) and presents
// today's entry BY DATE. These tests pin the iOS chain to
// the same shape: place-gated recording, re-offer on place
// resolution, date-only presentation, settled narration.
final class WearIveRunW15FixTests: XCTestCase {

    private func entry(
        place: String = "Kansas City, MO",
        day: Date = Date(timeIntervalSince1970: 1_762_560_000)
    ) -> WearIveRunEntry {
        WearIveRunEntry(
            dayStart: day,
            placeName: place,
            feelsLikeF: 45,
            actualF: 49,
            condition: "Cloudy",
            itemNames: ["Light Long Sleeve", "Light Tights"],
            itemKeys: ["light-long-sleeve", "light-tights"],
            heroImageReference: "hero-kc"
        )
    }

    // MARK: (a) Creation — the place gate

    func testRecordingRequiresAResolvedPlace() {
        // No SimplePlace yet (GPS first load, geocode in
        // flight): the recording must be refused — an entry
        // filed under "Loading..." is an entry lost.
        XCTAssertNil(WearIveRunHomePresentation.eligiblePlace(nil))
        // A resolved place admits exactly its simple form.
        XCTAssertEqual(
            WearIveRunHomePresentation.eligiblePlace(
                SimplePlace(city: "Kansas City", region: "Missouri")
            ),
            "Kansas City, MO"
        )
        XCTAssertEqual(
            WearIveRunHomePresentation.eligiblePlace(
                SimplePlace(city: "New York", region: "New York")
            ),
            "New York, NY"
        )
    }

    // MARK: (a)+(b) First resolution creates; the dock presents by date

    @MainActor
    func testFirstResolutionCreatesEntryAndElementPresentsIt() {
        let defaults = UserDefaults(suiteName: "w15-tests-\(UUID().uuidString)")!
        let store = WearIveRunStore(defaults: defaults)
        let model = WearIveRunCollectionModel(store: store)
        let e = entry()

        // Before the first resolution: nothing exists, no cue,
        // and the dock's state is .preAdd — the element absent.
        XCTAssertNil(model.todaysEntry(today: e.dayStart))
        XCTAssertEqual(model.cueCount, 0)
        XCTAssertEqual(
            WearIveRunMiniBarModel.state(
                todaysEntry: model.todaysEntry(today: e.dayStart),
                moment: .now, wasUpdatedThisSession: false
            ),
            .preAdd
        )

        // The first generation settles under its resolved place.
        model.recordSettled(e)
        XCTAssertEqual(model.cueCount, 1, "creation is the cue-worthy landing")

        // The dock presents it BY DATE: it is found even though
        // the place the user is now viewing is a different one —
        // the pre-fix place-keyed lookup (kept on the store)
        // demonstrably cannot find it from the viewed place.
        XCTAssertEqual(model.todaysEntry(today: e.dayStart), e)
        XCTAssertNil(store.todaysEntry(placeName: "New York, NY", today: e.dayStart))

        // Element presence given the entry, with the settled
        // narration — Android's first-frame line for this flow.
        let state = WearIveRunMiniBarModel.state(
            todaysEntry: model.todaysEntry(today: e.dayStart),
            moment: .now, wasUpdatedThisSession: model.todaysEntryWasUpdated
        )
        // RW-135 spec §9.1 RE-PIN: a creation's bar state is
        // the "Updated to {place}" form from its first frame.
        XCTAssertEqual(state, .updated(payload: .placeAtMoment("Kansas City, MO", .now)))
        XCTAssertEqual(
            WearIveRunNarration.line(for: state),
            "Updated to Kansas City, MO, Now"
        )
    }

    func testStorePresentsTodaysEntryByDateAlone() {
        let defaults = UserDefaults(suiteName: "w15-tests-\(UUID().uuidString)")!
        let store = WearIveRunStore(defaults: defaults)
        let today = Date(timeIntervalSince1970: 1_762_560_000)
        let yesterday = today.addingTimeInterval(-86_400)
        store.record(entry(place: "New York, NY", day: yesterday))
        XCTAssertNil(store.todaysEntry(today: today),
                     "yesterday's entry never presents as today's")
        store.record(entry(day: today))
        XCTAssertEqual(store.todaysEntry(today: today)?.placeName, "Kansas City, MO")
    }

    // MARK: Home wiring — source pins

    private func sourceFile(_ relativePath: String) throws -> String {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .appendingPathComponent(relativePath)
        guard let text = try? String(contentsOf: url, encoding: .utf8) else {
            throw XCTSkip("source of record unreachable at \(relativePath)")
        }
        return text
    }

    func testHomeReoffersRecordingWhenThePlaceResolves_sourcePin() throws {
        let home = try sourceFile("../RunWear/Views/WeatherOutfitView.swift")
        // The re-offer triggers, mirroring Android's keyed effect.
        XCTAssertTrue(home.contains(".onChange(of: viewModel.placeDisplayName)"),
                      "the recording must be re-offered when the geocode lands")
        XCTAssertTrue(home.contains(".onChange(of: viewModel.heroImageUrl)"))
        XCTAssertTrue(home.contains(".onChange(of: viewModel.selectedWeatherSnapshot?.feelsLikeFahrenheit)"))
        // The placeholder gate, at the recording itself.
        XCTAssertTrue(home.contains("WearIveRunHomePresentation.eligiblePlace(viewModel.simplePlace)"),
                      "recording must refuse an unresolved (placeholder) place")
        // The dock is session-keyed (GEN-3, superseding this
        // lane's gen-2 date key), never viewed-place-keyed.
        XCTAssertTrue(home.contains("collectionModel.sessionEntry()"),
                      "the dock must present the current session's entry")
        XCTAssertFalse(home.contains("todaysEntry(placeName: viewModel.placeDisplayName)"),
                       "the viewed-place lookup was the W-15 presentation defect")
    }

    // MARK: Morph mathematics (motion decision, 2026-11-04)

    func testMorphTintOpacityEndpointsAndMidpoint() {
        XCTAssertEqual(WearIveRunMorph.tintOpacity(progress: 0, isDark: false), 0.85, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.tintOpacity(progress: 0, isDark: true), 0.82, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.tintOpacity(progress: 1, isDark: false), 1.0, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.tintOpacity(progress: 1, isDark: true), 1.0, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.tintOpacity(progress: 0.5, isDark: false), 0.925, accuracy: 0.0001)
        // The cue's overshoot can never push opacity past solid.
        XCTAssertEqual(WearIveRunMorph.tintOpacity(progress: 1.03, isDark: false), 1.0, accuracy: 0.0001)
    }

    func testMorphHeightAndContentWindow() {
        XCTAssertEqual(WearIveRunMorph.height(mini: 56, expanded: 148, progress: 0), 56, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.height(mini: 56, expanded: 148, progress: 1), 148, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.height(mini: 56, expanded: 148, progress: 0.5), 102, accuracy: 0.0001)
        // Expanded-only content: out until 0.45, fully in at the
        // settle, half-way at the window's middle; drift +4 → 0.
        XCTAssertEqual(WearIveRunMorph.expandedContentOpacity(progress: 0), 0, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.expandedContentOpacity(progress: 0.45), 0, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.expandedContentOpacity(progress: 0.725), 0.5, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.expandedContentOpacity(progress: 1), 1, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.expandedContentOffset(progress: 0), 4, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.expandedContentOffset(progress: 1), 0, accuracy: 0.0001)
        // Radius tokens are equal in the iOS strip expression:
        // the interpolation is the decision's constant case.
        XCTAssertEqual(
            WearIveRunMorph.cornerRadius(progress: 0.5),
            WearIveRunMorph.miniCornerRadius, accuracy: 0.0001
        )
    }

    func testMorphChevronRotation() {
        // Continuous 180° rotation with progress (no swap).
        XCTAssertEqual(
            WearIveRunMorph.chevronRotationDegrees(progress: 0, reduceMotion: false, settledFullExpression: false),
            0, accuracy: 0.0001)
        XCTAssertEqual(
            WearIveRunMorph.chevronRotationDegrees(progress: 0.5, reduceMotion: false, settledFullExpression: false),
            90, accuracy: 0.0001)
        XCTAssertEqual(
            WearIveRunMorph.chevronRotationDegrees(progress: 1, reduceMotion: false, settledFullExpression: true),
            180, accuracy: 0.0001)
        // Reduced Motion: no rotation — the settled orientation
        // for the target state (swapped at the midpoint by the
        // view), whatever the progress value says.
        XCTAssertEqual(
            WearIveRunMorph.chevronRotationDegrees(progress: 0.5, reduceMotion: true, settledFullExpression: false),
            0, accuracy: 0.0001)
        XCTAssertEqual(
            WearIveRunMorph.chevronRotationDegrees(progress: 0.5, reduceMotion: true, settledFullExpression: true),
            180, accuracy: 0.0001)
    }

    func testMorphDriverSpringsAndGates() {
        // The decision's iOS spring table, exactly.
        XCTAssertEqual(WearIveRunMorph.springResponse(for: .cue), 0.46, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.springDampingFraction(for: .cue), 0.80, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.springResponse(for: .tap), 0.42, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.springDampingFraction(for: .tap), 0.92, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.springResponse(for: .scroll), 0.34, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.springDampingFraction(for: .scroll), 1.0, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.springResponse(for: .collapse), 0.34, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.springDampingFraction(for: .collapse), 1.0, accuracy: 0.0001)
        // Overshoot on the cue ONLY.
        XCTAssertTrue(WearIveRunMorph.permitsOvershoot(.cue))
        for driver in [WearIveRunMorphDriver.tap, .scroll, .collapse, .reducedMotion] {
            XCTAssertFalse(WearIveRunMorph.permitsOvershoot(driver), "\(driver)")
        }
        // Duration gates.
        XCTAssertEqual(WearIveRunMorph.durationGateSeconds(for: .cue), 0.50, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.durationGateSeconds(for: .tap), 0.45, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.durationGateSeconds(for: .scroll), 0.34, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.durationGateSeconds(for: .collapse), 0.32, accuracy: 0.0001)
        XCTAssertEqual(WearIveRunMorph.reducedMotionDurationSeconds, 0.15, accuracy: 0.0001)
    }

    func testMorphViewWiring_sourcePin() throws {
        let view = try sourceFile("../RunWear/Views/WearIveRunMiniBar.swift")
        // RE-PINNED for RW-152 §1 (Nov 9, 2026; supersedes the
        // RW-135 §3/§4.4 re-pin that stood here): the in-place
        // expansion morph is RESTORED as the one surface's state
        // change — the overlay container drives the morph's
        // height interpolation and expanded-content dissolve
        // from the one expansionProgress; the handoff fade that
        // replaced it under Direction A′ is removed with the
        // footer it served. The pins below verify the restored
        // wiring at the same strength.
        XCTAssertTrue(view.contains("WearIveRunMorph.height("),
                      "RW-152 §1: the container's height is the morph's interpolation of the two measured states")
        // RE-PINNED for RW-169 §7A (Nov 11, 2026; supersedes the
        // RW-152 §1 expandedContentOpacity wiring pin that stood
        // here): the dual-form ZStack — a complete mini form and
        // a complete expanded form composed simultaneously, the
        // expanded content cross-fading in over the morph's
        // window — is RETIRED (diagnosis D3). The overlay now
        // drives ONE unified surface whose single hierarchy is
        // repositioned by the same progress value.
        XCTAssertTrue(view.contains("WearIveRunUnifiedSurfaceView"),
                      "RW-169 §7A: the overlay drives one unified surface — one hierarchy, two geometries")
        XCTAssertFalse(view.contains("WearIveRunMorph.expandedContentOpacity"),
                      "RW-169 §7A: the dual-form dissolve window is retired with the dual-form ZStack")
        XCTAssertFalse(view.contains("handoffFade"),
                       "RW-152 §1: the scroll-position handoff is removed")
        XCTAssertTrue(view.contains("WearIveRunMorph.tintOpacity"),
                      "the tint layer's opacity — never the material's blur — is what the material carries")
        XCTAssertFalse(view.contains(".bouncy"), "the bouncy preset overshoots past the cap")
        XCTAssertFalse(view.contains(".snappy"), "the snappy preset is not in the decision's table")
        // The cue's pulse/haptic fire at the settle, not the driver.
        XCTAssertTrue(view.contains("fireCueSettle()"),
                      "the creation cue still settles through the one fireCueSettle path")
        // The W-1 jump-in affordance is explicit on the expanded card.
        XCTAssertTrue(view.contains("AppEnglish.wirOpenCollectionFull"))
    }
}

// MARK: - Session rule (GEN-3 lane I-WIR, 2026-11-04)
//
// Sol's correction (Nov 4, binding; supersedes once-per-day):
// one app session produces exactly ONE entry. Within the
// session the entry updates IN PLACE through every location
// and weather change — updates replace, never accumulate; the
// scrapbook keeps the session's last settled version; a new
// session starts a new entry. Entries are keyed by SESSION;
// the dock presents the CURRENT session's entry (the gen-2
// by-date dock key is the thing this rule replaces).
//
// Operational session definition (verbatim, as carried in the
// gate report): a session is one continuous period of app use
// beginning when the app process launches (cold start) and
// ending when that process terminates; backgrounding and
// returning to the same live process does not start a new
// session — only a new process does.
//
// The census evidence these tests kill (X-4 / X-5, recorded on
// Android; the rule is behavioral parity): three place
// resolutions minted three "Added" entries and ZERO "Update
// to…" narrations; the collection held three same-day chapters
// while the pinned TODAY card stayed on the first place and
// duplicated its chapter beneath it.
final class WearIveRunSessionRuleTests: XCTestCase {

    private var utcCalendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC")!
        return calendar
    }

    private func day(_ year: Int, _ month: Int, _ day: Int) -> Date {
        var comps = DateComponents()
        comps.year = year
        comps.month = month
        comps.day = day
        comps.hour = 12
        return utcCalendar.startOfDay(for: utcCalendar.date(from: comps)!)
    }

    private func entry(
        session: String,
        place: String,
        feels: Double,
        items: [String],
        day: Date,
        hero: String = "hero"
    ) -> WearIveRunEntry {
        WearIveRunEntry(
            dayStart: day,
            placeName: place,
            feelsLikeF: feels,
            actualF: feels + 2,
            condition: "Clear",
            itemNames: items,
            itemKeys: items.map { $0.lowercased() },
            heroImageReference: hero,
            sessionID: session
        )
    }

    @MainActor
    private func state(of model: WearIveRunCollectionModel) -> WearIveRunState {
        // The production derivation (WeatherOutfitView's dock):
        // narration kind read off the presented entry itself —
        // the Y-5 atomicity shape.
        let presented = model.sessionEntry()
        return WearIveRunMiniBarModel.state(
            todaysEntry: presented,
            moment: .now,
            wasUpdatedThisSession: presented?.wasUpdatedInSession ?? false
        )
    }

    // MARK: The session identity itself

    func testProcessSessionIDIsOneValueForTheProcess() {
        // One launch, one identity: every read in this process
        // returns the same value (a fresh process mints a new
        // one — that is the session boundary, by definition).
        XCTAssertFalse(WearIveRunSession.currentID.isEmpty)
        XCTAssertEqual(WearIveRunSession.currentID, WearIveRunSession.currentID)
    }

    func testSessionIdentityShape() {
        let d = day(2026, 11, 4)
        let a = entry(session: "s1", place: "Miami, FL", feels: 90, items: ["Tee"], day: d)
        let b = entry(session: "s2", place: "Miami, FL", feels: 90, items: ["Tee"], day: d)
        // Same day, same place, different sessions: two entries.
        XCTAssertNotEqual(a.id, b.id)
        XCTAssertEqual(a.id, "session|s1")
        // A legacy entry (no session) keeps its day+place identity.
        let legacy = WearIveRunEntry(
            dayStart: d, placeName: "Miami, FL", feelsLikeF: 90, actualF: 92,
            condition: "Clear", itemNames: ["Tee"], itemKeys: ["tee"],
            heroImageReference: "hero"
        )
        XCTAssertEqual(legacy.id, "\(Int(d.timeIntervalSince1970))|miami, fl")
    }

    // MARK: One entry per session — in-place updates (X-4/X-5a)

    @MainActor
    func testInSessionPlaceChangesKeepExactlyOneEntry_LastSettledWins() {
        let defaults = UserDefaults(suiteName: "gen3-iwir-\(UUID().uuidString)")!
        let store = WearIveRunStore(defaults: defaults)
        let model = WearIveRunCollectionModel(store: store, sessionID: "s1")
        let d = day(2026, 11, 4)

        // The walkthrough's three place resolutions, one session.
        model.recordSettled(entry(
            session: "s1", place: "Overland Park, KS", feels: 48,
            items: ["Light Long Sleeve", "Windbreaker"], day: d))
        XCTAssertEqual(model.entries.count, 1)

        model.recordSettled(entry(
            session: "s1", place: "New York, NY", feels: 72,
            items: ["Tee", "Shorts"], day: d))
        XCTAssertEqual(model.entries.count, 1, "a place change replaces, never accumulates")

        let miami = entry(
            session: "s1", place: "Miami, FL", feels: 90,
            items: ["Tank Top", "Shorts"], day: d)
        model.recordSettled(miami)
        XCTAssertEqual(model.entries.count, 1)
        // The scrapbook keeps the session's LAST settled version
        // — carrying its update narration kind AND its C-7
        // payload on itself (Y-5: the two in-session place moves
        // were narrated updates; GEN-5: the payload is the place
        // that changed, "Miami, FL").
        XCTAssertEqual(model.sessionEntry(), miami.settingNarration(wasUpdated: true, payload: .place("Miami, FL")))
        XCTAssertEqual(model.sessionEntry()?.placeDisplayName, "Miami, FL")
        XCTAssertEqual(model.sessionEntry()?.feelsLikeF, 90)
        // And it is what a fresh read of the store holds.
        XCTAssertEqual(
            WearIveRunStore(defaults: defaults).entries,
            [miami.settingNarration(wasUpdated: true, payload: .place("Miami, FL"))])
    }

    @MainActor
    func testUpdateNarrationsAfterTheFirstAdd_NeverAFreshAddedPerPlace() {
        let defaults = UserDefaults(suiteName: "gen3-iwir-\(UUID().uuidString)")!
        let model = WearIveRunCollectionModel(
            store: WearIveRunStore(defaults: defaults), sessionID: "s1")
        let d = day(2026, 11, 4)

        // First add: the session's one "Added".
        model.recordSettled(entry(
            session: "s1", place: "Overland Park, KS", feels: 48,
            items: ["Light Long Sleeve", "Windbreaker"], day: d))
        XCTAssertEqual(model.cueCount, 1)
        // RW-135 spec §9.1 RE-PIN: the first add's state is
        // the "Updated to {place}" form.
        XCTAssertEqual(state(of: model), .updated(payload: .placeAtMoment("Overland Park, KS", .now)))
        XCTAssertEqual(
            WearIveRunNarration.line(for: state(of: model)),
            "Updated to Overland Park, KS, Now")

        // Place + kit change: narration-from-diff — "Update to"
        // the place that changed, never a second "Added".
        // GEN-5 (RW-28, C-7) SUPERSEDES the WS-4 garment payload
        // this pin carried ("Update to Tee"): the payload is the
        // new PLACE, always.
        model.recordSettled(entry(
            session: "s1", place: "New York, NY", feels: 72,
            items: ["Tee", "Shorts"], day: d))
        // RW-135 §7.1/§7.4 RE-PIN: a place update no longer cues
        // (the creation cue is the only pulse) — the counter
        // stands at 1; the update moves the narration VERSION.
        XCTAssertEqual(model.cueCount, 1)
        XCTAssertEqual(model.narrationVersion, 2)
        XCTAssertEqual(state(of: model), .updated(payload: .placeAtMoment("New York, NY", .now)))
        XCTAssertEqual(
            WearIveRunNarration.line(for: state(of: model)),
            "Updated to New York, NY, Now")

        // Place-only change (same kit): still an update — the
        // bar must never announce a place home has moved past,
        // and never mint a fresh "Added Miami".
        model.recordSettled(entry(
            session: "s1", place: "Miami, FL", feels: 90,
            items: ["Tee", "Shorts"], day: d))
        // RW-135 RE-PIN (as above): still no second cue — the
        // line change is the narration version's third state
        // (creation, New York, Miami).
        XCTAssertEqual(model.cueCount, 1)
        XCTAssertEqual(model.narrationVersion, 3)
        XCTAssertEqual(state(of: model), .updated(payload: .placeAtMoment("Miami, FL", .now)))
        XCTAssertEqual(model.sessionEntry()?.placeDisplayName, "Miami, FL")
    }

    func testClassifierPlaceMoveIsANarratedUpdate_NotSilent() {
        let d = day(2026, 11, 4)
        let overlandPark = entry(
            session: "s1", place: "Overland Park, KS", feels: 48,
            items: ["Tee", "Shorts"], day: d)
        let miamiSameKit = entry(
            session: "s1", place: "Miami, FL", feels: 90,
            items: ["Tee", "Shorts"], day: d)
        XCTAssertEqual(
            WearIveRunLandingClassifier.classify(existing: overlandPark, incoming: miamiSameKit),
            .placeUpdated)
        // Weather-only at the same place stays silent (D-07).
        let miamiWarmer = entry(
            session: "s1", place: "Miami, FL", feels: 92,
            items: ["Tee", "Shorts"], day: d)
        XCTAssertEqual(
            WearIveRunLandingClassifier.classify(existing: miamiSameKit, incoming: miamiWarmer),
            .silentUpdate)
    }

    @MainActor
    func testWeatherOnlySettleInSessionUpdatesInPlaceSilently() {
        let defaults = UserDefaults(suiteName: "gen3-iwir-\(UUID().uuidString)")!
        let model = WearIveRunCollectionModel(
            store: WearIveRunStore(defaults: defaults), sessionID: "s1")
        let d = day(2026, 11, 4)
        model.recordSettled(entry(
            session: "s1", place: "Overland Park, KS", feels: 48,
            items: ["Light Long Sleeve", "Windbreaker"], day: d, hero: "hero-1"))
        // Same place, same kit; numbers and hero settle again.
        model.recordSettled(entry(
            session: "s1", place: "Overland Park, KS", feels: 50,
            items: ["Light Long Sleeve", "Windbreaker"], day: d, hero: "hero-2"))
        XCTAssertEqual(model.entries.count, 1)
        XCTAssertEqual(model.sessionEntry()?.feelsLikeF, 50)
        XCTAssertEqual(model.sessionEntry()?.heroImageReference, "hero-2")
        // Recorded, but no cue and no narration flip: an async
        // landing is not a driver.
        XCTAssertEqual(model.cueCount, 1)
        // RW-135 spec §9.1 RE-PIN: the standing creation form.
        XCTAssertEqual(state(of: model), .updated(payload: .placeAtMoment("Overland Park, KS", .now)))
    }

    // MARK: Pinned == chapter identity (X-5b)

    func testPinnedEntryIsTheSessionsChapterEntry_AndLiftingItLeavesNoDuplicate() {
        let today = day(2026, 11, 4)
        let yesterday = day(2026, 11, 3)
        let olderMiami = entry(
            session: "s0", place: "Miami, FL", feels: 88,
            items: ["Tee"], day: yesterday)
        let sessionMiami = entry(
            session: "s1", place: "Miami, FL", feels: 90,
            items: ["Tank Top"], day: today)
        let newYork = entry(
            session: "s0", place: "New York, NY", feels: 72,
            items: ["Tee"], day: yesterday)
        let entries = [sessionMiami, olderMiami, newYork]

        // The pin IS the session's chapter entry: the Miami
        // chapter's cover is the very entry the pin presents.
        let pinned = WearIveRunCollection.sessionEntry(from: entries, sessionID: "s1")
        XCTAssertEqual(pinned, sessionMiami)
        let allChapters = WearIveRunCollection.chapters(
            from: entries, filter: .all, calendar: utcCalendar)
        let miamiChapter = allChapters.first { $0.placeName == "Miami, FL" }
        XCTAssertEqual(miamiChapter?.cover.id, pinned?.id)

        // Lifted out (what the collection view renders), the
        // entry appears in NO chapter — it is presented exactly
        // once, as the pin — while its chapter survives on its
        // remaining session.
        let unpinned = entries.filter { $0.id != pinned?.id }
        let chapters = WearIveRunCollection.chapters(
            from: unpinned, filter: .all, calendar: utcCalendar)
        XCTAssertFalse(chapters.flatMap(\.entries).contains { $0.id == pinned?.id })
        let miamiAfter = chapters.first { $0.placeName == "Miami, FL" }
        XCTAssertEqual(miamiAfter?.cover, olderMiami)
        XCTAssertEqual(chapters.count, 2, "chapters still group by location")
    }

    // MARK: A new session starts a new entry

    @MainActor
    func testNewSessionStartsANewEntry_PreviousSessionUntouched() {
        let defaults = UserDefaults(suiteName: "gen3-iwir-\(UUID().uuidString)")!
        let store = WearIveRunStore(defaults: defaults)
        let d = day(2026, 11, 4)
        let first = WearIveRunCollectionModel(store: store, sessionID: "s1")
        let miami = entry(
            session: "s1", place: "Miami, FL", feels: 90,
            items: ["Tank Top"], day: d)
        first.recordSettled(miami)

        // A new process ≈ a new model over the same store.
        let second = WearIveRunCollectionModel(store: store, sessionID: "s2")
        XCTAssertNil(second.sessionEntry(), "the new session owns no entry yet")
        let overlandPark = entry(
            session: "s2", place: "Overland Park, KS", feels: 48,
            items: ["Light Long Sleeve"], day: d)
        second.recordSettled(overlandPark)

        XCTAssertEqual(store.entries.count, 2)
        XCTAssertEqual(first.sessionEntry(), miami, "the prior session's entry is untouched")
        XCTAssertEqual(second.sessionEntry(), overlandPark)
        XCTAssertEqual(second.cueCount, 1, "the new session's first settle is a creation")
        // RW-135 spec §9.1 RE-PIN: the new session's creation form.
        XCTAssertEqual(state(of: second), .updated(payload: .placeAtMoment("Overland Park, KS", .now)))
    }

    // MARK: The dock presents the current session's entry

    @MainActor
    func testDockPresentsCurrentSessionEntryWhileADifferentPlaceIsViewed() {
        let defaults = UserDefaults(suiteName: "gen3-iwir-\(UUID().uuidString)")!
        let store = WearIveRunStore(defaults: defaults)
        let model = WearIveRunCollectionModel(store: store, sessionID: "s1")
        let d = day(2026, 11, 4)
        // The W-15 walkthrough scenario, session-keyed: the
        // session's entry settled at Kansas City; the user is
        // now VIEWING New York.
        let kansasCity = entry(
            session: "s1", place: "Kansas City, MO", feels: 45,
            items: ["Light Long Sleeve", "Light Tights"], day: d)
        model.recordSettled(kansasCity)

        XCTAssertEqual(model.sessionEntry(), kansasCity)
        XCTAssertNil(
            store.todaysEntry(placeName: "New York, NY", today: d, calendar: utcCalendar),
            "the viewed place has no entry — the dock must not depend on it")
        // The narration names the SESSION ENTRY's place.
        // RW-135 spec §9.1 RE-PIN: the creation form.
        XCTAssertEqual(state(of: model), .updated(payload: .placeAtMoment("Kansas City, MO", .now)))
        XCTAssertEqual(
            WearIveRunNarration.line(for: state(of: model)),
            "Updated to Kansas City, MO, Now")
    }

    @MainActor
    func testTrashRemovesTheSessionEntry_AndALaterSettleRecreatesIt() {
        let defaults = UserDefaults(suiteName: "gen3-iwir-\(UUID().uuidString)")!
        let store = WearIveRunStore(defaults: defaults)
        let model = WearIveRunCollectionModel(store: store, sessionID: "s1")
        let d = day(2026, 11, 4)
        model.recordSettled(entry(
            session: "s1", place: "Miami, FL", feels: 90,
            items: ["Tank Top"], day: d))
        // Browsing has since moved the VIEW to New York; trash
        // still removes the presented (session) entry.
        model.removeSessionEntry()
        XCTAssertTrue(model.entries.isEmpty)
        XCTAssertEqual(state(of: model), .preAdd)
        // A later settle in the same session re-creates it —
        // a fresh "Added", as after any trash.
        model.recordSettled(entry(
            session: "s1", place: "Miami, FL", feels: 91,
            items: ["Tank Top"], day: d))
        XCTAssertEqual(model.entries.count, 1)
        // RW-135 spec §9.1 RE-PIN: a settle re-creating the
        // entry after trash reads in the creation form.
        XCTAssertEqual(state(of: model), .updated(payload: .placeAtMoment("Miami, FL", .now)))
    }

    // MARK: Legacy rows — decoded, preserved, never adopted

    func testLegacyEntriesDecodeUntouched_AndAreNeverAdopted() {
        let defaults = UserDefaults(suiteName: "gen3-iwir-\(UUID().uuidString)")!
        let d = day(2026, 11, 4)
        // A payload as the pre-session build wrote it: no
        // sessionID key at all (dates encode as seconds since
        // the reference date under the default strategy).
        let legacyJSON = """
        [{"dayStart":\(d.timeIntervalSinceReferenceDate),\
        "placeName":"Miami, FL","feelsLikeF":88,"actualF":90,\
        "condition":"Clear","itemNames":["Tee"],"itemKeys":["tee"],\
        "heroImageReference":"hero-legacy"}]
        """
        defaults.set(Data(legacyJSON.utf8), forKey: "wearIveRun.entries.v1")

        let store = WearIveRunStore(defaults: defaults)
        XCTAssertEqual(store.entries.count, 1, "legacy history must load, not wipe")
        let legacy = store.entries[0]
        XCTAssertEqual(legacy.sessionID, "")
        XCTAssertEqual(legacy.placeName, "Miami, FL")
        XCTAssertEqual(legacy.id, "\(Int(d.timeIntervalSince1970))|miami, fl")

        // A new session settling the same place on the same day
        // does NOT adopt or merge the legacy row: the session
        // mints its own entry and the legacy row stands.
        store.record(entry(
            session: "s-new", place: "Miami, FL", feels: 90,
            items: ["Tank Top"], day: d))
        XCTAssertEqual(store.entries.count, 2)
        XCTAssertTrue(store.entries.contains(legacy))
        // Both live in the one Miami chapter (grouped by
        // location); its day count counts DAYS, not sessions.
        let chapters = WearIveRunCollection.chapters(
            from: store.entries, filter: .all, calendar: utcCalendar)
        XCTAssertEqual(chapters.count, 1)
        XCTAssertEqual(chapters[0].entries.count, 2)
        XCTAssertEqual(chapters[0].dayCount, 1)
    }

    // MARK: Facet atomicity (census Y-5)

    @MainActor
    func testFacetsCommitAtomicallyAcrossAPlaceChange() {
        let defaults = UserDefaults(suiteName: "gen3-iwir-\(UUID().uuidString)")!
        let model = WearIveRunCollectionModel(
            store: WearIveRunStore(defaults: defaults), sessionID: "s1")
        let d = day(2026, 11, 4)
        model.recordSettled(entry(
            session: "s1", place: "Overland Park, KS", feels: 48,
            items: ["Light Long Sleeve", "Windbreaker"], day: d, hero: "hero-overland"))
        model.recordSettled(entry(
            session: "s1", place: "Miami, FL", feels: 90,
            items: ["Tank Top", "Shorts"], day: d, hero: "hero-miami"))

        // Read the persisted value back ONCE, through the JSON
        // round trip: narration kind, place, weather, kit, and
        // photo are facets of this single decoded value — there
        // is no second read from which a stale facet could come.
        let persisted = WearIveRunStore(defaults: defaults).entries
        XCTAssertEqual(persisted.count, 1)
        let settled = persisted[0]
        XCTAssertEqual(settled.placeDisplayName, "Miami, FL")
        XCTAssertEqual(settled.feelsLikeF, 90)
        XCTAssertEqual(settled.itemNames, ["Tank Top", "Shorts"])
        XCTAssertEqual(settled.heroImageReference, "hero-miami")
        XCTAssertTrue(settled.wasUpdatedInSession)
        // The narration computed from THIS value names THIS
        // value's payload: "Update to Miami, FL" over the Miami
        // entry — the build-21 shape (an update naming one
        // settle's payload over another settle's entry) cannot
        // be produced, because both halves read the same value.
        // GEN-5 (RW-28, C-7) SUPERSEDES the garment payload this
        // pin carried ("Update to Tank Top"): the payload is the
        // place that changed.
        let narration = WearIveRunMiniBarModel.state(
            todaysEntry: settled, moment: .now,
            wasUpdatedThisSession: settled.wasUpdatedInSession)
        XCTAssertEqual(narration, .updated(payload: .placeAtMoment("Miami, FL", .now)))
        XCTAssertEqual(
            WearIveRunNarration.line(for: narration), "Updated to Miami, FL, Now")
        XCTAssertEqual(
            // RW-135 re-pin: fixture day injected as now — the
            // day form derives from the recorded day (§7.2).
            WearIveRunNarration.expandedLine(for: settled, formattedFeelsLike: "90°", now: settled.dayStart),
            // GEN-5 supersession (FA-34): the expanded line names
            // the outfit's items rather than counting them.
            "Miami, FL · Today — 90° feels like · Tank Top · Shorts")
    }

    @MainActor
    func testNarrationKindSurvivesModelRecreation_AndSilentSettlesPreserveIt() {
        let defaults = UserDefaults(suiteName: "gen3-iwir-\(UUID().uuidString)")!
        let store = WearIveRunStore(defaults: defaults)
        let d = day(2026, 11, 4)
        let first = WearIveRunCollectionModel(store: store, sessionID: "s1")
        first.recordSettled(entry(
            session: "s1", place: "Overland Park, KS", feels: 48,
            items: ["Light Long Sleeve"], day: d))
        first.recordSettled(entry(
            session: "s1", place: "Miami, FL", feels: 90,
            items: ["Tank Top"], day: d))

        // Home's view (and with it the collection model) is
        // recreated mid-session: the narration kind is still the
        // update form, because it was never the model's to lose —
        // it is stored on the entry.
        let recreated = WearIveRunCollectionModel(store: store, sessionID: "s1")
        XCTAssertEqual(recreated.sessionEntry()?.wasUpdatedInSession, true)
        // GEN-5 (RW-28, C-7): the surviving payload is the place
        // that changed — supersedes the garment payload ("Tank
        // Top") this pin carried under WS-4.
        XCTAssertEqual(state(of: recreated), .updated(payload: .placeAtMoment("Miami, FL", .now)))

        // A weather-only settle updates the numbers and keeps
        // the narration kind it found.
        recreated.recordSettled(entry(
            session: "s1", place: "Miami, FL", feels: 92,
            items: ["Tank Top"], day: d))
        XCTAssertEqual(recreated.sessionEntry()?.feelsLikeF, 92)
        XCTAssertEqual(recreated.sessionEntry()?.wasUpdatedInSession, true)
        XCTAssertEqual(state(of: recreated), .updated(payload: .placeAtMoment("Miami, FL", .now)))
    }

    // MARK: Served-hero identity (census Y-10)

    func testChapterCoverIsTheRecordedServedHero_NeverReResolved() {
        // The chapter renders the reference the entry recorded
        // at settle time — the photo actually served for that
        // place in that session — verbatim.
        let d = day(2026, 11, 4)
        let newHaven = entry(
            session: "s1", place: "New Haven, MO", feels: 53,
            items: ["Tee", "Shorts"], day: d, hero: "served-teal-runner")
        let chapters = WearIveRunCollection.chapters(
            from: [newHaven], filter: .all, calendar: utcCalendar)
        XCTAssertEqual(chapters.first?.cover.heroImageReference, "served-teal-runner")
        XCTAssertEqual(chapters.first?.cover, newHaven)
    }

    // MARK: Source pins (view-layer wiring)

    private func sourceFile(_ relativePath: String) throws -> String {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent()
            .appendingPathComponent(relativePath)
        guard let text = try? String(contentsOf: url, encoding: .utf8) else {
            throw XCTSkip("source of record unreachable at \(relativePath)")
        }
        return text
    }

    func testSessionWiring_sourcePins() throws {
        let home = try sourceFile("../RunWear/Views/WeatherOutfitView.swift")
        // Recording stamps the model's session identity.
        XCTAssertTrue(home.contains("sessionID: collectionModel.sessionID"),
                      "every recording must carry the current session's identity")
        // The dock presents the session entry and trashes it by
        // session, not by viewed place or date.
        XCTAssertTrue(home.contains("collectionModel.sessionEntry()"))
        XCTAssertTrue(home.contains("collectionModel.removeSessionEntry()"))
        // The collection pins the session entry and lifts it out
        // of the chapters.
        // RE-PINNED for RW-155 (Dec 2026): the lift is no longer
        // the entry-level `$0.id != pin.id` filter — that lift
        // left a same-day sibling session in the chapter, which
        // still presented the pinned day beneath the pin. The
        // view now routes through the model's day-level rule
        // (the whole pinned day at the pinned place leaves the
        // chapter arithmetic); the intent of the original pin —
        // the pinned entry can never duplicate into its chapter —
        // is preserved and strengthened.
        let collection = try sourceFile("../RunWear/Views/WearIveRunCollectionView.swift")
        XCTAssertTrue(collection.contains("model.sessionEntry()"),
                      "the pin must be the current session's entry")
        XCTAssertTrue(collection.contains("WearIveRunCollection.unpinnedEntries"),
                      "RW-155: the pinned day at the pinned place must be lifted out of the chapter arithmetic")
        XCTAssertFalse(collection.contains("todaysEntries"),
                       "the date-keyed pin was the X-5 defect's other half")
        // Y-10: the recorded hero is the SERVED hero (the view
        // model's flag target — the photo on screen), never the
        // view's locally recomputed default fallback.
        // GEN-3 train merge (I-HERO x I-WIR): the pin is updated
        // to the merged expression — served hero first, the
        // always-available gated resolution only when nothing has
        // been served yet (see WeatherOutfitView's merge note).
        // RE-PINNED for RW-169 §7E.3 (Nov 11, 2026; narrows
        // the GEN-3 merge pin that stood here): the entry
        // stamps the REMOTE serve on screen at settle time —
        // a bundled fallback serve is never recorded as the
        // entry's hero reference.
        XCTAssertTrue(home.contains("heroImageReference: viewModel.heroImageUrl ?? \"\""),
                      "RW-169 §7E.3: the entry stamps the remote serve on screen at settle time, never a fallback serve")
        // And the collection renders the recorded reference
        // verbatim — it re-resolves nothing at open time.
        // (RW-152 §3 note, Nov 9, 2026: the collection still
        // never re-resolves WHICH photo an entry carries — the
        // recorded reference is the identity of record; the
        // resolver only re-signs that same photo's storage path
        // at render, which is a load of the recorded reference,
        // not a re-resolution.)
        XCTAssertTrue(collection.contains("entry.heroImageReference"))
        XCTAssertFalse(collection.contains("FallbackImageProvider"),
                       "the collection must never re-resolve a chapter's photo")
    }
}
