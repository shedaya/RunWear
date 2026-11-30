import Foundation
import CoreLocation

// MARK: - RW-93: the launch-gate decision
//
// On a cold relaunch, CLLocationManager can read .notDetermined
// until its first authorization callback lands — even when the
// user granted permission long ago and used it minutes earlier
// (Sol's build-28 walkthrough: the full-screen "Location Access
// Needed" gate stood for ~2 s on relaunch, over a granted
// permission). A gate may render only on a RESOLVED status: the
// seeded value is trusted when it is already determined (a
// determined status never reads stale in that direction), and
// the first delegate callback resolves every other case.
enum LaunchGateResolution {
    /// Whether the full-screen permission gate may render now.
    /// An unresolved .notDetermined shows the loading skeleton
    /// instead — never the gate.
    static func showsPermissionGate(
        status: CLAuthorizationStatus,
        hasResolvedAuthorization: Bool,
        hasManualWeather: Bool
    ) -> Bool {
        status == .notDetermined && hasResolvedAuthorization && !hasManualWeather
    }
}

/// RW-EMU-1: the location-failure taxonomy shared with Android.
/// Two buckets only, because the right user copy and retry
/// posture differ exactly along this line:
/// - `noFixAvailable`: the provider ANSWERED — there is no fix
///   to have right now (CoreLocation's
///   `kCLErrorLocationUnknown`). Copy points at conditions
///   (indoors, thick walls) and retrying from a better spot.
/// - `noAnswer`: the provider never answered — a deadline
///   expired, or an error that is not a "no fix" answer.
///   Copy points at checking location services and retrying.
enum LocationFailureBucket: String, Equatable {
    case noFixAvailable = "no_fix_available"
    case noAnswer = "no_answer"
}

/// RW-EMU-1: the synthetic error published through the SAME
/// `locationError` channel when a deadline expires with neither
/// a fix nor an error from CoreLocation — so silence and error
/// are handled by one code path downstream.
struct FirstFixTimeoutError: Error, Equatable {}

enum LocationFailureTaxonomy {
    /// Map any error arriving on the location channel into its
    /// bucket. Only `kCLErrorLocationUnknown` is an answered
    /// "no fix"; the first-fix timeout and every other error
    /// are "no answer".
    static func bucket(for error: Error) -> LocationFailureBucket {
        if error is FirstFixTimeoutError { return .noAnswer }
        if let clError = error as? CLError, clError.code == .locationUnknown {
            return .noFixAvailable
        }
        return .noAnswer
    }
}

/// RW-162 G2 (device verdict, Nov 10, 2026): the freshness
/// rule an explicit Current Location tap is judged by lives
/// with the pure models (FreshFixPolicy in
/// RW26CollectionModels.swift) so the test target pins it
/// directly; this service is its executor (requestFreshLocation
/// below).
@MainActor
class LocationService: NSObject, ObservableObject {
    @Published var location: CLLocation?
    @Published var authorizationStatus: CLAuthorizationStatus = .notDetermined
    @Published var locationError: Error?
    /// RW-EMU-1: the bucket of the currently published
    /// `locationError`, resolved at publish time so consumers
    /// drive their failure-form copy from it directly.
    @Published private(set) var locationFailureBucket: LocationFailureBucket?
    /// RW-93: true once the authorization status is known for
    /// THIS launch — the seeded status was already determined,
    /// or the manager's first authorization callback has landed.
    /// Until then a .notDetermined reading is unproven and no
    /// permission gate may render from it.
    @Published private(set) var hasResolvedAuthorization = false

    private let locationManager = CLLocationManager()

    override init() {
        super.init()
        locationManager.delegate = self
        locationManager.desiredAccuracy = kCLLocationAccuracyKilometer
        // W-19 (GEN-2): seed the published status from the manager
        // itself. The default (.notDetermined) otherwise misreports
        // an already-granted permission until the first delegate
        // callback lands, and onboarding's location step branched
        // on that stale value.
        authorizationStatus = locationManager.authorizationStatus
        // RW-93: a seeded DETERMINED status is a resolution; a
        // seeded .notDetermined is not (it may be the cold-launch
        // transient) — the delegate callback below resolves it.
        hasResolvedAuthorization = authorizationStatus != .notDetermined
    }

    func requestPermission() {
        locationManager.requestWhenInUseAuthorization()
    }

    // MARK: RW-EMU-1: the single request owner + first-fix deadline

    /// The first fix's deadline: if CoreLocation neither
    /// delivers nor errors within this window, a timeout is
    /// published through `locationError` (bucket `.noAnswer`).
    /// Internal (not private) so tests can shorten it.
    var firstFixDeadlineSeconds: TimeInterval = 20

    /// True while ONE one-shot fix request is in flight.
    /// Concurrent `ensureFix()` callers coalesce onto it.
    private(set) var fixInFlight = false
    private var firstFixDeadlineTask: Task<Void, Never>?

    /// The ONE entry point for a one-shot fix. Before RW-EMU-1
    /// the authorization callback and the onboarding step each
    /// called `requestLocation()` ~0.2 s apart and the two
    /// requests raced on the same one-shot channel; now both
    /// call sites (and ContentView) come here, and a call made
    /// while a request is already in flight is a no-op — the
    /// in-flight request's answer serves every caller.
    func ensureFix() {
        guard !fixInFlight else { return }
        fixInFlight = true
        locationError = nil
        locationFailureBucket = nil
        locationManager.requestLocation()
        firstFixDeadlineTask?.cancel()
        let deadline = firstFixDeadlineSeconds
        firstFixDeadlineTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(deadline * 1_000_000_000))
            guard !Task.isCancelled else { return }
            self?.publishFirstFixTimeout()
        }
    }

    /// Kept as the coalescing entry point's alias: every legacy
    /// caller now routes through `ensureFix()` too, so there is
    /// no second path that can issue a competing request.
    func requestLocation() {
        ensureFix()
    }

    /// The deadline fired with no fix and no error: publish the
    /// timeout through the same channel a delegate error uses.
    private func publishFirstFixTimeout() {
        // An explicit fresh-fix request (RW-162 G2) owns its own
        // bounded window; the one-shot deadline must not publish
        // over it.
        guard fixInFlight, freshFixRequestedAt == nil else { return }
        fixInFlight = false
        firstFixDeadlineTask = nil
        let error = FirstFixTimeoutError()
        locationError = error
        locationFailureBucket = LocationFailureTaxonomy.bucket(for: error)
    }

    /// A fix or an error settled the in-flight request: the
    /// deadline no longer applies.
    private func settleFixRequest() {
        fixInFlight = false
        firstFixDeadlineTask?.cancel()
        firstFixDeadlineTask = nil
    }

    // MARK: RW-162 G2: the explicit Current Location request

    /// When an explicit fresh-fix request started, if one is
    /// in flight; fixes arriving meanwhile are judged by
    /// FreshFixPolicy and a stale cached fix is never published
    /// as the tap's answer.
    private var freshFixRequestedAt: Date?
    /// The newest fix seen during the window (the fallback if
    /// no fresh fix lands before it closes).
    private var bestFixInWindow: CLLocation?
    private var freshFixTimer: Task<Void, Never>?

    /// The Current Location tap's request (ContentView wires
    /// both explicit taps here): continuous updates until a
    /// FRESH fix lands or the bounded window closes.
    func requestFreshLocation() {
        locationError = nil
        locationFailureBucket = nil
        freshFixRequestedAt = Date()
        bestFixInWindow = nil
        locationManager.requestLocation()
        locationManager.startUpdatingLocation()
        freshFixTimer?.cancel()
        freshFixTimer = Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(FreshFixPolicy.windowSeconds * 1_000_000_000))
            guard !Task.isCancelled else { return }
            self?.closeFreshFixWindow()
        }
    }

    /// A fix arrived (the delegate's seam): while a fresh-fix
    /// request is in flight, a fresh fix publishes and closes
    /// the window at once; a stale one is held as the fallback
    /// and NOT published (publishing it is the build-27 bug —
    /// the tap answered with the previous city). Outside a
    /// request, every fix publishes as before.
    fileprivate func receiveFix(_ fix: CLLocation) {
        // RW-EMU-1: any delivered fix settles the one-shot
        // request (and cancels its deadline), whatever door
        // asked for it.
        settleFixRequest()
        guard let requestedAt = freshFixRequestedAt else {
            location = fix
            return
        }
        if bestFixInWindow == nil
            || fix.timestamp >= bestFixInWindow!.timestamp {
            bestFixInWindow = fix
        }
        if FreshFixPolicy.isFresh(fixDate: fix.timestamp, requestedAt: requestedAt) {
            location = fix
            endFreshFixWindow()
        }
    }

    /// The timer's close: the window ended without a fresh
    /// fix — publish the best fix seen (the tap still answers)
    /// and stop the updates the request started.
    private func closeFreshFixWindow() {
        if freshFixRequestedAt != nil, let best = bestFixInWindow {
            location = best
        }
        endFreshFixWindow()
    }

    private func endFreshFixWindow() {
        freshFixRequestedAt = nil
        bestFixInWindow = nil
        freshFixTimer?.cancel()
        freshFixTimer = nil
        locationManager.stopUpdatingLocation()
    }

    /// A location error arrived: during a fresh-fix window a
    /// transient failure (kCLErrorLocationUnknown is routine
    /// for one-shot requests) must not kill the request — the
    /// window's own deadline decides. Outside a window the
    /// error publishes as before.
    fileprivate func receiveError(_ error: Error) {
        if freshFixRequestedAt != nil { return }
        // RW-EMU-1: the error settles the one-shot request and
        // publishes WITH its taxonomy bucket, so consumers
        // (onboarding's first-look step, ContentView's GPS mode)
        // render the failure form for the right bucket.
        settleFixRequest()
        locationError = error
        locationFailureBucket = LocationFailureTaxonomy.bucket(for: error)
    }
}

extension LocationService: CLLocationManagerDelegate {
    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        Task { @MainActor in
            // RW-162 G2: a delivery batch is chronological —
            // its LAST fix is the newest. The pre-fix code took
            // `locations.first`, the stalest fix in the batch.
            if let fix = locations.last {
                receiveFix(fix)
            }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        Task { @MainActor in
            receiveError(error)
        }
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        Task { @MainActor in
            authorizationStatus = manager.authorizationStatus
            // RW-93: the first callback resolves this launch's
            // authorization, whatever it reports.
            hasResolvedAuthorization = true
            if manager.authorizationStatus == .authorizedWhenInUse ||
               manager.authorizationStatus == .authorizedAlways {
                // RW-EMU-1: the authorization callback is one of
                // the two historical requesters; it now goes
                // through the single coalescing owner, so its
                // request and the onboarding step's can no
                // longer race.
                ensureFix()
            }
        }
    }
}
