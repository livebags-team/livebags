import Foundation

/// A bag: a position in one Doppler token, held in the LiveBags wallet on this phone (or paper).
public struct Bag: Codable, Identifiable, Hashable {
    public var id: String
    public var token: String
    public var symbol: String
    public var decimals: Int
    public var entryPriceUsd: Double
    public var amount: Double
    public var takeProfitPct: Double
    public var stopLossPct: Double
    public var paper: Bool
    public var openedAt: Date
    public var lastPriceUsd: Double?
    public var closed: Bool = false
    public var closedPriceUsd: Double?
    public var closeTx: String?

    public init(token: String, symbol: String, decimals: Int, entryPriceUsd: Double, amount: Double, takeProfitPct: Double, stopLossPct: Double, paper: Bool) {
        id = UUID().uuidString; self.token = token; self.symbol = symbol; self.decimals = decimals
        self.entryPriceUsd = entryPriceUsd; self.amount = amount; self.takeProfitPct = takeProfitPct; self.stopLossPct = stopLossPct
        self.paper = paper; openedAt = Date(); lastPriceUsd = entryPriceUsd
    }

    public func pnlPct(_ price: Double) -> Double { entryPriceUsd > 0 ? (price / entryPriceUsd - 1) * 100 : 0 }
    public func pnlUsd(_ price: Double) -> Double { (price - entryPriceUsd) * amount }
}

/// Bags kept on the phone (shared with the lock-screen intent through the app group).
public enum BagStore {
    private static let d = UserDefaults(suiteName: "group.com.castlemints.livebags.doppler") ?? .standard
    public static var all: [Bag] {
        get { (d.data(forKey: "bags").flatMap { try? JSONDecoder().decode([Bag].self, from: $0) }) ?? [] }
        set { d.set(try? JSONEncoder().encode(newValue), forKey: "bags") }
    }
    public static func get(_ id: String) -> Bag? { all.first { $0.id == id } }
    public static func put(_ b: Bag) { var a = all.filter { $0.id != b.id }; a.insert(b, at: 0); all = a }
}

#if canImport(ActivityKit)
import ActivityKit

/// What the lock-screen Live Activity shows. Stage drives Bagsy: open, armed (half zipped), signing,
/// confirming, done, failed.
public struct BagActivityAttributes: ActivityAttributes {
    public struct ContentState: Codable, Hashable {
        public var priceUsd: Double
        public var pnlPct: Double
        public var pnlUsd: Double
        public var stage: String
        public var detail: String?
        public init(priceUsd: Double, pnlPct: Double, pnlUsd: Double, stage: String = "open", detail: String? = nil) {
            self.priceUsd = priceUsd; self.pnlPct = pnlPct; self.pnlUsd = pnlUsd; self.stage = stage; self.detail = detail
        }
    }
    public var bagId: String
    public var symbol: String
    public var entryPriceUsd: Double
    public var takeProfitPct: Double
    public var stopLossPct: Double
    public var paper: Bool
    public init(bag: Bag) {
        bagId = bag.id; symbol = bag.symbol; entryPriceUsd = bag.entryPriceUsd
        takeProfitPct = bag.takeProfitPct; stopLossPct = bag.stopLossPct; paper = bag.paper
    }
}
#endif
