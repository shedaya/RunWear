import WidgetKit
import SwiftUI

// MARK: - RunWear watch complications (RW-2, Dec 2026)
//
// WidgetKit complications for the watch app, built to the
// widget spec §2 / RW-6.17: hero = the comfort-adjusted
// feels-like temperature; line = the top item's name; families
// Circular / Rectangular / Inline. The extension fetches
// nothing and solves nothing — it renders the shared
// WatchComplicationSnapshot (the phone's WidgetLastGood record
// pushed over WatchConnectivity, or the watch app's own latest
// solve, newest-wins), so the wrist can never show a second,
// divergent truth. With no snapshot it renders the authored
// empty state — never a fabricated temperature.

struct RunWearComplicationEntry: TimelineEntry {
    let date: Date
    let snapshot: WatchComplicationSnapshot?
}

struct RunWearComplicationProvider: TimelineProvider {
    /// Gallery/placeholder sample — clearly a sample frame, the
    /// phone widget's placeholder precedent.
    static let sampleSnapshot = WatchComplicationSnapshot(
        adjustedFeelsLikeF: 62,
        actualF: 64,
        conditionText: "Partly Cloudy",
        windMph: 8,
        topItemName: "Tee",
        bottomItemName: "Shorts",
        locationName: "New York",
        unitIsCelsius: false,
        savedAt: Date()
    )

    func placeholder(in context: Context) -> RunWearComplicationEntry {
        RunWearComplicationEntry(date: Date(), snapshot: Self.sampleSnapshot)
    }

    func getSnapshot(in context: Context, completion: @escaping (RunWearComplicationEntry) -> Void) {
        if context.isPreview {
            completion(RunWearComplicationEntry(date: Date(), snapshot: Self.sampleSnapshot))
        } else {
            completion(currentEntry())
        }
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<RunWearComplicationEntry>) -> Void) {
        // One entry now; hourly refresh keeps an aging snapshot
        // moving (the phone widget's cadence). Writers also
        // reload timelines directly on every publish.
        let now = Date()
        let next = now.addingTimeInterval(60 * 60)
        completion(Timeline(
            entries: [RunWearComplicationEntry(
                date: now, snapshot: WatchComplicationSnapshotStore.load())],
            policy: .after(next)))
    }

    private func currentEntry() -> RunWearComplicationEntry {
        RunWearComplicationEntry(
            date: Date(), snapshot: WatchComplicationSnapshotStore.load())
    }
}

struct RunWearComplicationWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(
            kind: "RunWearWatchComplications",
            provider: RunWearComplicationProvider()
        ) { entry in
            WatchComplicationView(entry: entry)
        }
        .configurationDisplayName(AppStrings.widgetName)
        .description(AppStrings.widgetDescription)
        .supportedFamilies([
            .accessoryCircular,
            .accessoryRectangular,
            .accessoryInline
        ])
    }
}

@main
struct RunWearWatchWidgets: WidgetBundle {
    var body: some Widget {
        RunWearComplicationWidget()
    }
}
