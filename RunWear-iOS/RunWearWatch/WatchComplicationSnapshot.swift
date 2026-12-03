import Foundation

// MARK: - Watch complication snapshot (RW-2, Dec 2026)
//
// The watchOS complications' data plane. Spec (widget spec §2 /
// RW-6.17): hero = the comfort-adjusted feels-like temperature;
// line = the top item's name; the SAME snapshot the phone widget
// renders, at parity — one truth, never a second solve invented
// for the wrist.
//
// Two writers, one store, newest-wins by `savedAt`:
//   - the PHONE's WatchConnectivity manager pulls its
//     WidgetLastGood record (converted in WidgetLastGood.swift)
//     into the application context on activation, on preference
//     syncs, and on every store save — the same NOW-frame
//     record the phone widget renders, over the existing
//     WatchConnectivity path (the literal spec path; the view
//     layer never pushes anything watch-ward, RW-70);
//   - the WATCH app publishes its own NOW solve (RW-23 frame:
//     comfort-adjusted feels-like keyed recommendation) whenever
//     it fetches or re-derives one, so the complication stays
//     true when the watch is used on its own.
// The store lives in the App Group shared by the watch app and
// its complication extension. The extension fetches nothing and
// invents nothing: with no snapshot it renders the authored
// empty state, never a fabricated temperature.
//
// Membered into: the iOS app (wire conversion), the watch app,
// the watch complication extension, and the tests.

public struct WatchComplicationSnapshot: Codable, Equatable {
    /// Comfort-adjusted feels-like, Fahrenheit — the hero.
    public var adjustedFeelsLikeF: Double
    /// The day's actual temperature, Fahrenheit.
    public var actualF: Double
    /// Condition label from the same frame ("Cloudy", "Rain", …).
    public var conditionText: String
    /// Wind, mph, from the same frame.
    public var windMph: Double
    /// The recommendation's top item — the spec's "line".
    public var topItemName: String
    /// The recommendation's bottom item, when the frame has one.
    public var bottomItemName: String?
    /// Display place name from the same frame.
    public var locationName: String
    /// The unit the publishing side had selected; the extension
    /// renders in this unit (it has no settings surface of its
    /// own — the same rule the phone widget follows).
    public var unitIsCelsius: Bool
    /// When the publishing side made this recommendation.
    public var savedAt: Date

    public init(
        adjustedFeelsLikeF: Double,
        actualF: Double,
        conditionText: String,
        windMph: Double,
        topItemName: String,
        bottomItemName: String?,
        locationName: String,
        unitIsCelsius: Bool,
        savedAt: Date
    ) {
        self.adjustedFeelsLikeF = adjustedFeelsLikeF
        self.actualF = actualF
        self.conditionText = conditionText
        self.windMph = windMph
        self.topItemName = topItemName
        self.bottomItemName = bottomItemName
        self.locationName = locationName
        self.unitIsCelsius = unitIsCelsius
        self.savedAt = savedAt
    }

    // MARK: Rendering (the phone widget's format rules, mirrored)

    /// The hero: the adjusted feels-like in the snapshot's unit
    /// — the exact rule WidgetLastGood.formatTemperature applies
    /// on the phone widget ("62°F" / "17°C").
    public var heroText: String {
        Self.format(adjustedFeelsLikeF, celsius: unitIsCelsius)
    }

    /// "Actual 64°F · Wind 8 mph · Partly Cloudy" — the phone
    /// widget's supporting line verbatim in shape (actual, wind,
    /// condition).
    public var supportingLine: String {
        "Actual \(Self.format(actualF, celsius: unitIsCelsius))"
            + " · Wind \(Int(windMph.rounded())) mph"
            + " · \(conditionText)"
    }

    /// The inline family's single line: hero + top item.
    public var inlineText: String {
        "\(heroText) \(topItemName)"
    }

    static func format(_ fahrenheit: Double, celsius: Bool) -> String {
        let value = celsius ? (fahrenheit - 32) * 5 / 9 : fahrenheit
        return "\(Int(value.rounded()))\(celsius ? "°C" : "°F")"
    }

    // MARK: WatchConnectivity wire form

    /// The application-context key the phone publishes under.
    public static let wireKey = "complicationSnapshot"

    /// Plist-safe dictionary form (the application context
    /// carries property-list types only; the date travels as a
    /// time interval).
    public var wireDictionary: [String: Any] {
        var dict: [String: Any] = [
            "adjustedFeelsLikeF": adjustedFeelsLikeF,
            "actualF": actualF,
            "conditionText": conditionText,
            "windMph": windMph,
            "topItemName": topItemName,
            "locationName": locationName,
            "unitIsCelsius": unitIsCelsius,
            "savedAt": savedAt.timeIntervalSince1970
        ]
        if let bottomItemName { dict["bottomItemName"] = bottomItemName }
        return dict
    }

    public init?(wireDictionary dict: [String: Any]) {
        guard let adjusted = dict["adjustedFeelsLikeF"] as? Double,
              let actual = dict["actualF"] as? Double,
              let condition = dict["conditionText"] as? String,
              let wind = dict["windMph"] as? Double,
              let top = dict["topItemName"] as? String,
              let location = dict["locationName"] as? String,
              let celsius = dict["unitIsCelsius"] as? Bool,
              let saved = dict["savedAt"] as? Double
        else { return nil }
        self.init(
            adjustedFeelsLikeF: adjusted,
            actualF: actual,
            conditionText: condition,
            windMph: wind,
            topItemName: top,
            bottomItemName: dict["bottomItemName"] as? String,
            locationName: location,
            unitIsCelsius: celsius,
            savedAt: Date(timeIntervalSince1970: saved)
        )
    }
}

/// The snapshot's store: the App Group the watch app and its
/// complication extension share. Newest-wins on save — an older
/// writer (a stale phone context arriving after the watch's own
/// fresher solve) never overwrites a newer record.
public enum WatchComplicationSnapshotStore {
    public static let appGroupID = "group.com.uptimeventures.runwear"
    public static let defaultsKey = "watchComplicationSnapshot.v1"

    public static func save(
        _ snapshot: WatchComplicationSnapshot,
        defaults: UserDefaults? = UserDefaults(suiteName: appGroupID)
    ) {
        guard let defaults else { return }
        if let existing = load(defaults: defaults), existing.savedAt > snapshot.savedAt {
            return
        }
        guard let data = try? JSONEncoder().encode(snapshot) else { return }
        defaults.set(data, forKey: defaultsKey)
    }

    public static func load(
        defaults: UserDefaults? = UserDefaults(suiteName: appGroupID)
    ) -> WatchComplicationSnapshot? {
        guard let defaults,
              let data = defaults.data(forKey: defaultsKey)
        else { return nil }
        return try? JSONDecoder().decode(WatchComplicationSnapshot.self, from: data)
    }
}
