import Foundation
import WatchConnectivity

/// Manages Watch Connectivity for syncing preferences between iOS and watchOS
class WatchConnectivityManager: NSObject, ObservableObject {
    static let shared = WatchConnectivityManager()

    @Published var genderPreference: GenderPreference = .unisex
    @Published var temperatureUnit: TemperatureUnit = LocaleUnits.defaultTemperatureUnit
    @Published var comfortLevel: ComfortLevel = .neutral

    private override init() {
        super.init()
        loadLocalPreferences()

        if WCSession.isSupported() {
            let session = WCSession.default
            session.delegate = self
            session.activate()
        }
    }

    // MARK: - Local Persistence

    private func loadLocalPreferences() {
        if let saved = UserDefaults.standard.string(forKey: "genderPreference"),
           let preference = GenderPreference(rawValue: saved) {
            genderPreference = preference
        }

        if let saved = UserDefaults.standard.string(forKey: "temperatureUnit"),
           let unit = TemperatureUnit(rawValue: saved) {
            temperatureUnit = unit
        }

        if let saved = UserDefaults.standard.object(forKey: "comfortLevel") as? Int,
           let level = ComfortLevel.fromStoredRawValue(saved) {
            comfortLevel = level
        }
    }

    private func saveLocalPreferences() {
        UserDefaults.standard.set(genderPreference.rawValue, forKey: "genderPreference")
        UserDefaults.standard.set(temperatureUnit.rawValue, forKey: "temperatureUnit")
        UserDefaults.standard.set(comfortLevel.rawValue, forKey: "comfortLevel")
    }

    // MARK: - Sync to Watch

    /// RW-2: the latest widget snapshot's wire form, carried in
    /// every application-context publish alongside the
    /// preferences (updateApplicationContext replaces the whole
    /// context, so the snapshot must ride every composition).
    private var complicationSnapshotWire: [String: Any]?

    func syncPreferencesToWatch() {
        guard WCSession.default.activationState == .activated else { return }

        var context: [String: Any] = [
            "genderPreference": genderPreference.rawValue,
            "temperatureUnit": temperatureUnit.rawValue,
            "comfortLevel": comfortLevel.rawValue
        ]
        if let complicationSnapshotWire {
            context[WatchComplicationSnapshot.wireKey] = complicationSnapshotWire
        }

        do {
            try WCSession.default.updateApplicationContext(context)
        } catch {
            print("WatchConnectivity: Failed to sync to watch: \(error)")
        }
    }

    /// RW-2: publish the phone widget's last-good record to the
    /// watch complications — the same snapshot, over the existing
    /// WatchConnectivity path (widget spec §2). Called from the
    /// one NOW-frame publish chokepoint in WeatherViewModel.
    func publishWidgetSnapshot(_ record: WidgetLastGood) {
        let snapshot = WatchComplicationSnapshot(
            adjustedFeelsLikeF: record.feelsLikeF,
            actualF: record.temperatureF,
            conditionText: record.conditionText,
            windMph: record.windMph,
            topItemName: record.topBaseName,
            bottomItemName: record.bottomName,
            locationName: record.locationName,
            unitIsCelsius: record.unitIsCelsius,
            savedAt: record.savedAt
        )
        complicationSnapshotWire = snapshot.wireDictionary
        syncPreferencesToWatch()
    }

    func updateGenderPreference(_ preference: GenderPreference) {
        genderPreference = preference
        saveLocalPreferences()
        syncPreferencesToWatch()
    }

    func updateTemperatureUnit(_ unit: TemperatureUnit) {
        temperatureUnit = unit
        saveLocalPreferences()
        syncPreferencesToWatch()
    }

    func updateComfortLevel(_ level: ComfortLevel) {
        comfortLevel = level
        saveLocalPreferences()
        syncPreferencesToWatch()
    }
}

// MARK: - WCSessionDelegate

extension WatchConnectivityManager: WCSessionDelegate {
    func session(_ session: WCSession, activationDidCompleteWith activationState: WCSessionActivationState, error: Error?) {
        if activationState == .activated {
            syncPreferencesToWatch()
        }
    }

    func sessionDidBecomeInactive(_ session: WCSession) {
        // Required for iOS
    }

    func sessionDidDeactivate(_ session: WCSession) {
        // Required for iOS
        WCSession.default.activate()
    }

    func session(_ session: WCSession, didReceiveApplicationContext applicationContext: [String: Any]) {
        DispatchQueue.main.async { [weak self] in
            self?.processReceivedContext(applicationContext)
        }
    }

    func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        DispatchQueue.main.async { [weak self] in
            self?.processReceivedContext(message)
        }
    }

    private func processReceivedContext(_ context: [String: Any]) {
        if let genderRaw = context["genderPreference"] as? String,
           let gender = GenderPreference(rawValue: genderRaw) {
            genderPreference = gender
        }

        if let unitRaw = context["temperatureUnit"] as? String,
           let unit = TemperatureUnit(rawValue: unitRaw) {
            temperatureUnit = unit
        }

        if let levelRaw = context["comfortLevel"] as? Int,
           let level = ComfortLevel.fromStoredRawValue(levelRaw) {
            comfortLevel = level
        }

        saveLocalPreferences()
    }
}
