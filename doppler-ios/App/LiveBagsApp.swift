import ActivityKit
import LiveBagsCore
import SwiftUI

@main
struct LiveBagsApp: App {
    @StateObject private var model = Model()
    var body: some Scene {
        WindowGroup { ContentView().environmentObject(model) }
    }
}

/// App state: the LiveBags wallet, bags, and the Live Activities that put them on the lock screen.
@MainActor
final class Model: ObservableObject {
    let api = Api()
    @Published var address: String? = Vault.address
    @Published var ethWei: String = "0"
    @Published var payout: String = Vault.payout ?? ""
    @Published var faceID: Bool = Vault.faceIDToSell
    @Published var bags: [Bag] = BagStore.all
    @Published var message: String?
    @Published var recent: [Api.Recent] = []
    private var poll: Task<Void, Never>?

    init() { startPolling() }

    func makeWallet() {
        do { address = try Vault.ensure(); refresh() } catch { message = error.localizedDescription }
    }

    func savePayout() {
        let p = payout.trimmingCharacters(in: .whitespaces)
        if p.isEmpty { Vault.payout = nil; message = "Sales stay in your LiveBags wallet"; return }
        guard Evm.isAddress(p) else { message = "That isn't a 0x address"; return }
        Vault.payout = p; payout = Vault.payout ?? p; message = "Sales pay out to your main wallet"
    }

    func setFaceID(_ on: Bool) { Vault.faceIDToSell = on; faceID = on }

    func refresh() {
        Task {
            if let a = address, let h = try? await api.holdings(a, tokens: []) { ethWei = h.eth }
            if let r = try? await api.recent(limit: 12) { recent = r }
        }
    }

    /// A $100 paper bag on [token], pinned to the lock screen.
    func paperBag(_ token: String) {
        Task {
            do {
                let s = try await api.token(token)
                guard let p = s.priceUsd, p > 0 else { message = "No live price right now"; return }
                let bag = Bag(token: token, symbol: (s.token.symbol ?? "?").uppercased(), decimals: s.token.decimals ?? 18,
                              entryPriceUsd: p, amount: 100 / p, takeProfitPct: 10, stopLossPct: 10, paper: true)
                add(bag)
            } catch { message = error.localizedDescription }
        }
    }

    /// Buys [usd] of [token] with ETH from the LiveBags wallet through its Doppler pool, then pins it.
    func buy(_ token: String, usd: Double) {
        guard let me = address else { message = "Make your LiveBags wallet first"; return }
        Task {
            do {
                let s = try await api.token(token)
                guard let ethUsd = s.numeraire.usd, ethUsd > 0, ["ETH", "WETH"].contains(s.numeraire.symbol) else {
                    message = "LiveBags buys tokens that trade against ETH for now"; return
                }
                let wei = Dec.raw(usd / ethUsd, decimals: 18)
                message = "Signing on your phone…"
                let plan = try await api.trade(token, side: "buy", amount: wei, wallet: me, recipient: nil)
                let tx = try await Trader.run(api, steps: plan.steps)
                let dec = s.token.decimals ?? 18
                let got = Dec.amount(plan.quote.amountOut, decimals: dec)
                var bag = Bag(token: token, symbol: (s.token.symbol ?? "?").uppercased(), decimals: dec,
                              entryPriceUsd: got > 0 ? usd / got : (s.priceUsd ?? 0), amount: got, takeProfitPct: 20, stopLossPct: 15, paper: false)
                bag.closeTx = nil
                add(bag)
                message = "Bought · basescan.org/tx/\(tx)"
                // Allow the router to sell it now, so the lock-screen sale is a single transaction.
                let sell = try await api.trade(token, side: "sell", amount: plan.quote.amountOut, wallet: me, recipient: Vault.payout)
                try await Trader.run(api, steps: sell.steps.filter { $0.kind != "swap" })
                refresh()
            } catch { message = error.localizedDescription }
        }
    }

    private func add(_ bag: Bag) {
        BagStore.put(bag); bags = BagStore.all
        let state = BagActivityAttributes.ContentState(priceUsd: bag.entryPriceUsd, pnlPct: 0, pnlUsd: 0)
        do {
            _ = try Activity.request(attributes: BagActivityAttributes(bag: bag), content: ActivityContent(state: state, staleDate: nil), pushType: nil)
        } catch { message = "Live Activities are off for LiveBags: \(error.localizedDescription)" }
    }

    /// While the app runs, prices refresh every 10 s. Once the app is in the background, iOS only lets the
    /// lock screen update by push (APNs), which needs the Apple developer account.
    private func startPolling() {
        poll = Task { [weak self] in
            while !Task.isCancelled {
                await self?.tick()
                try? await Task.sleep(nanoseconds: 10_000_000_000)
            }
        }
    }

    private func tick() async {
        let open = BagStore.all.filter { !$0.closed }
        guard !open.isEmpty, let prices = try? await api.prices(open.map(\.token)) else { bags = BagStore.all; return }
        for var b in open {
            guard let p = prices.first(where: { $0.address.lowercased() == b.token.lowercased() })?.priceUsd else { continue }
            b.lastPriceUsd = p; BagStore.put(b)
            for a in Activity<BagActivityAttributes>.activities where a.attributes.bagId == b.id {
                var s = a.content.state
                guard s.stage == "open" || s.stage == "armed" else { continue }
                s.priceUsd = p; s.pnlPct = b.pnlPct(p); s.pnlUsd = b.pnlUsd(p)
                await a.update(ActivityContent(state: s, staleDate: Date().addingTimeInterval(120)))
            }
        }
        bags = BagStore.all
    }
}
