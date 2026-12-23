#if canImport(ActivityKit)
import ActivityKit
import Foundation

/// Bagsy's taps on the iPhone lock screen. The Live Activity's button runs an App Intent in the app's own
/// process without unlocking the phone: the first tap arms (half zipped), a second within 6 seconds signs
/// the sale with the wallet key in the Keychain and sends it through the token's Doppler pool, and the
/// Live Activity follows it to "zipped shut" with what came back.
public enum LockScreenSale {
    static let armWindow: TimeInterval = 6
    private static let d = UserDefaults(suiteName: "group.com.castlemints.livebags.doppler") ?? .standard

    static func activity(_ bagId: String) -> Activity<BagActivityAttributes>? {
        Activity<BagActivityAttributes>.activities.first { $0.attributes.bagId == bagId }
    }

    static func update(_ bagId: String, _ change: (inout BagActivityAttributes.ContentState) -> Void) async {
        guard let a = activity(bagId) else { return }
        var s = a.content.state
        change(&s)
        await a.update(ActivityContent(state: s, staleDate: nil))
    }

    public static func tap(bagId: String, api: Api = Api()) async {
        let key = "armed.\(bagId)"
        let armedAt = d.double(forKey: key)
        if armedAt == 0 || Date().timeIntervalSince1970 - armedAt > armWindow {
            d.set(Date().timeIntervalSince1970, forKey: key)
            await update(bagId) { $0.stage = "armed"; $0.detail = "Tap again to sell" }
            return
        }
        d.removeObject(forKey: key)
        await sell(bagId: bagId, api: api)
    }

    public static func sell(bagId: String, api: Api = Api()) async {
        guard var bag = BagStore.get(bagId), !bag.closed else { return }
        if bag.paper {
            let price = bag.lastPriceUsd ?? bag.entryPriceUsd
            bag.closed = true; bag.closedPriceUsd = price; BagStore.put(bag)
            await finish(bag, price: price, detail: "Paper bag closed")
            return
        }
        await update(bagId) { $0.stage = "signing"; $0.detail = "Signing on your phone…" }
        do {
            let (eth, tx) = try await Trader.sell(api, bag: bag) { phase in
                if phase == .confirming { await update(bagId) { $0.stage = "confirming"; $0.detail = "Sent · confirming on Base…" } }
            }
            let exit = bag.lastPriceUsd ?? bag.entryPriceUsd
            bag.closed = true; bag.closedPriceUsd = exit; bag.closeTx = tx; BagStore.put(bag)
            let to = Vault.payout != nil ? "to your main wallet" : "to your LiveBags wallet"
            await finish(bag, price: exit, detail: String(format: "Sent ≈ %.5f ETH %@", eth, to))
        } catch {
            await update(bagId) { $0.stage = "open"; $0.detail = "Not sold: \(error.localizedDescription)" }
        }
    }

    static func finish(_ bag: Bag, price: Double, detail: String) async {
        guard let a = activity(bag.id) else { return }
        let s = BagActivityAttributes.ContentState(priceUsd: price, pnlPct: bag.pnlPct(price), pnlUsd: bag.pnlUsd(price), stage: "done", detail: detail)
        await a.end(ActivityContent(state: s, staleDate: nil), dismissalPolicy: .after(Date().addingTimeInterval(60 * 30)))
    }
}
#endif
