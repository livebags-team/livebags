import Foundation

/// The LiveBags for Doppler API (the same Vercel functions the web app and Android use). Prices come from
/// each token's Doppler pool on Base; trades are built unsigned and the phone signs them.
public struct Api {
    public var base: URL
    public init(base: URL = URL(string: "https://livebags-doppler.vercel.app")!) { self.base = base }

    public struct Failure: Error, LocalizedError { public let message: String; public var errorDescription: String? { message } }

    private func get<T: Decodable>(_ path: String, _ query: [String: String]) async throws -> T {
        var c = URLComponents(url: base.appendingPathComponent(path), resolvingAgainstBaseURL: false)!
        c.queryItems = (["chain": "base"].merging(query) { $1 }).map { URLQueryItem(name: $0.key, value: $0.value) }
        let (data, res) = try await URLSession.shared.data(from: c.url!)
        return try decode(data, res)
    }

    private func post<T: Decodable>(_ op: String, _ body: [String: Any]) async throws -> T {
        var c = URLComponents(url: base.appendingPathComponent("api/phone"), resolvingAgainstBaseURL: false)!
        c.queryItems = [URLQueryItem(name: "op", value: op), URLQueryItem(name: "chain", value: "base")]
        var req = URLRequest(url: c.url!)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "content-type")
        req.httpBody = try JSONSerialization.data(withJSONObject: body.merging(["chain": "base"]) { $1 })
        let (data, res) = try await URLSession.shared.data(for: req)
        return try decode(data, res)
    }

    private func decode<T: Decodable>(_ data: Data, _ res: URLResponse) throws -> T {
        if let h = res as? HTTPURLResponse, !(200..<300).contains(h.statusCode) {
            let msg = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["error"] as? String
            throw Failure(message: msg ?? "LiveBags API returned \(h.statusCode)")
        }
        return try JSONDecoder().decode(T.self, from: data)
    }

    // MARK: shapes
    public struct Token: Decodable { public let address: String; public let name: String?; public let symbol: String?; public let decimals: Int?; public let image: String? }
    public struct Numeraire: Decodable { public let symbol: String; public let decimals: Int; public let usd: Double? }
    public struct TokenState: Decodable { public let token: Token; public let numeraire: Numeraire; public let priceUsd: Double?; public let priceNumeraire: Double?; public let marketCapUsd: Double? }
    public struct Price: Decodable { public let address: String; public let symbol: String?; public let decimals: Int?; public let priceUsd: Double?; public let numeraire: String?; public let numeraireUsd: Double? }
    struct Prices: Decodable { let tokens: [Price] }
    public struct Recent: Decodable { public let address: String; public let name: String?; public let symbol: String?; public let image: String? }
    public struct Balance: Decodable { public let address: String; public let balance: String }
    public struct Holdings: Decodable { public let eth: String; public let tokens: [Balance] }
    public struct Quote: Decodable { public let amountIn: String; public let amountOut: String; public let minAmountOut: String }
    public struct Step: Decodable { public let label: String; public let to: String; public let data: String; public let value: String; public let kind: String }
    public struct Plan: Decodable { public let quote: Quote; public let steps: [Step]; public let ethIn: Bool?; public let ethOut: Bool? }
    public struct Prep: Decodable { public let chainId: UInt64; public let nonce: UInt64; public let gasLimit: String; public let maxFeePerGas: String; public let maxPriorityFeePerGas: String; public let maxGasCostWei: String }
    struct Sent: Decodable { let hash: String }
    public struct Receipt: Decodable { public let status: String; public let feeWei: String? }

    // MARK: calls
    public func token(_ address: String) async throws -> TokenState { try await get("api/token", ["address": address]) }
    public func prices(_ tokens: [String]) async throws -> [Price] { (try await get("api/phone", ["op": "prices", "tokens": tokens.joined(separator: ",")]) as Prices).tokens }
    public func recent(limit: Int = 20) async throws -> [Recent] { try await get("api/recent", ["limit": String(limit)]) }
    public func holdings(_ wallet: String, tokens: [String]) async throws -> Holdings { try await get("api/phone", ["op": "holdings", "wallet": wallet, "tokens": tokens.joined(separator: ",")]) }
    public func trade(_ token: String, side: String, amount: String, wallet: String, recipient: String?) async throws -> Plan {
        var b: [String: Any] = ["address": token, "side": side, "amount": amount, "wallet": wallet, "eth": true, "slippageBps": "300"]
        if let r = recipient { b["recipient"] = r }
        return try await post("trade", b)
    }
    public func prepare(from: String, step: Step) async throws -> Prep { try await post("prepare", ["from": from, "to": step.to, "data": step.data, "value": step.value]) }
    public func send(_ raw: String) async throws -> String { (try await post("send", ["raw": raw]) as Sent).hash }
    public func receipt(_ hash: String) async throws -> Receipt { try await get("api/phone", ["op": "receipt", "hash": hash]) }
    public func logoURL(_ image: String?) -> URL? {
        guard let image, !image.isEmpty else { return nil }
        var c = URLComponents(url: base.appendingPathComponent("api/logo"), resolvingAgainstBaseURL: false)!
        c.queryItems = [URLQueryItem(name: "u", value: image)]
        return c.url
    }
}
