import ActivityKit
import AppIntents
import LiveBagsCore
import SwiftUI
import WidgetKit

@main
struct LiveBagsWidgets: WidgetBundle {
    var body: some Widget { BagLiveActivity() }
}

private let indigo = Color(red: 0.36, green: 0.36, blue: 0.90)
private let green = Color(red: 0.16, green: 0.69, blue: 0.45)
private let red = Color(red: 0.90, green: 0.28, blue: 0.30)

/// The bag on the iPhone lock screen and in the Dynamic Island: PnL from the Doppler pool, the way to
/// the targets, and Bagsy as the sell button.
struct BagLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: BagActivityAttributes.self) { ctx in
            LockCard(a: ctx.attributes, s: ctx.state)
                .padding(14)
                .activityBackgroundTint(Color.black.opacity(0.82))
                .activitySystemActionForegroundColor(.white)
        } dynamicIsland: { ctx in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { Text("$" + ctx.attributes.symbol).bold() }
                DynamicIslandExpandedRegion(.trailing) { Pnl(s: ctx.state) }
                DynamicIslandExpandedRegion(.bottom) { BagsyButton(a: ctx.attributes, s: ctx.state) }
            } compactLeading: {
                Text(ctx.attributes.symbol).font(.caption2).bold()
            } compactTrailing: {
                Text(String(format: "%+.1f%%", ctx.state.pnlPct)).font(.caption2).foregroundStyle(ctx.state.pnlPct >= 0 ? green : red)
            } minimal: {
                Text(ctx.state.pnlPct >= 0 ? "▲" : "▼").foregroundStyle(ctx.state.pnlPct >= 0 ? green : red)
            }
        }
    }
}

struct Pnl: View {
    let s: BagActivityAttributes.ContentState
    var body: some View {
        VStack(alignment: .trailing, spacing: 2) {
            Text(String(format: "%+.2f%%", s.pnlPct)).font(.system(.title3, design: .monospaced)).bold()
                .foregroundStyle(s.pnlPct >= 0 ? green : red)
            Text(String(format: "%@$%.2f", s.pnlUsd >= 0 ? "+" : "−", abs(s.pnlUsd))).font(.caption).foregroundStyle(.secondary)
        }
    }
}

struct LockCard: View {
    let a: BagActivityAttributes
    let s: BagActivityAttributes.ContentState
    var body: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 6) {
                    Text("$" + a.symbol).font(.headline).foregroundStyle(.white)
                    Text(a.paper ? "Paper" : "LiveBags wallet").font(.caption2).padding(.horizontal, 6).padding(.vertical, 2)
                        .background(indigo.opacity(0.35)).clipShape(Capsule()).foregroundStyle(.white)
                }
                Pnl(s: s)
                Text(s.detail ?? "Doppler pool · Base").font(.caption2).foregroundStyle(.white.opacity(0.75)).lineLimit(1)
            }
            Spacer()
            BagsyButton(a: a, s: s)
        }
    }
}

struct BagsyButton: View {
    let a: BagActivityAttributes
    let s: BagActivityAttributes.ContentState
    var label: String {
        switch s.stage {
        case "armed": return "Tap again"
        case "signing": return "Signing…"
        case "confirming": return "Confirming…"
        case "done": return "Zipped ✓"
        default: return a.paper ? "Close" : "Sell"
        }
    }
    var zip: Double { ["armed": 0.5, "signing": 0.6, "confirming": 0.8, "done": 1.0][s.stage] ?? 0 }
    var body: some View {
        let content = VStack(spacing: 4) {
            ZStack {
                RoundedRectangle(cornerRadius: 14).fill(indigo).frame(width: 54, height: 58)
                Rectangle().fill(Color.white.opacity(0.9)).frame(width: 54 * zip, height: 4).offset(y: -18)
                Text(s.pnlPct >= 0 ? "◡" : "︵").font(.title2).foregroundStyle(.white).offset(y: 6)
            }
            Text(label).font(.caption2).bold().foregroundStyle(.white)
        }
        if s.stage == "done" || s.stage == "signing" || s.stage == "confirming" {
            content
        } else if UserDefaults(suiteName: "group.com.castlemints.livebags.doppler")?.bool(forKey: "faceIDToSell") == true {
            Button(intent: TapBagsySecureIntent(bagId: a.bagId)) { content }.buttonStyle(.plain)
        } else {
            Button(intent: TapBagsyIntent(bagId: a.bagId)) { content }.buttonStyle(.plain)
        }
    }
}
