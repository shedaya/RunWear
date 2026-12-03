import WidgetKit
import SwiftUI

// MARK: - Complication views (RW-2)
//
// One composition per family, each laid out for its own canvas
// (the settled glance rule — no stretched compositions):
//   Circular:    the hero temperature over the top item's name.
//   Rectangular: the hero, the top item, and the supporting
//                line (actual · wind · condition) — the phone
//                widget's line structure at wrist scale.
//   Inline:      one line — hero + top item.
// Complications are tinted by the watch face, so the views use
// the semantic primary/secondary colors and let the face own
// the color; the hero carries the accentable treatment.

struct WatchComplicationView: View {
    @Environment(\.widgetFamily) var family
    let entry: RunWearComplicationEntry

    var body: some View {
        switch family {
        case .accessoryCircular:
            circular
        case .accessoryRectangular:
            rectangular
        case .accessoryInline:
            inline
        default:
            rectangular
        }
    }

    // MARK: Circular

    private var circular: some View {
        ZStack {
            AccessoryWidgetBackground()
            VStack(spacing: 0) {
                Text(entry.snapshot?.heroText ?? "--°")
                    .font(.system(.title3, design: .rounded).weight(.bold))
                    .widgetAccentable()
                if let snapshot = entry.snapshot {
                    Text(snapshot.topItemName)
                        .font(.caption2)
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                        .foregroundStyle(.secondary)
                }
            }
        }
    }

    // MARK: Rectangular

    private var rectangular: some View {
        Group {
            if let snapshot = entry.snapshot {
                VStack(alignment: .leading, spacing: 1) {
                    Text(snapshot.heroText)
                        .font(.system(.title2, design: .rounded).weight(.bold))
                        .widgetAccentable()
                    Text(snapshot.topItemName)
                        .font(.body.weight(.semibold))
                        .lineLimit(1)
                    Text(snapshot.supportingLine)
                        .font(.caption2)
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                        .foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                VStack(alignment: .leading, spacing: 1) {
                    Text("RunWear")
                        .font(.system(.headline, design: .rounded).weight(.bold))
                        .widgetAccentable()
                    Text(AppStrings.widgetOpenRunwear)
                        .font(.callout)
                        .lineLimit(2)
                        .foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
    }

    // MARK: Inline

    private var inline: some View {
        Group {
            if let snapshot = entry.snapshot {
                Text(snapshot.inlineText)
            } else {
                Text("RunWear")
            }
        }
    }
}
