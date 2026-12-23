import Foundation

/// Signs and sends a Doppler trade from the phone wallet, one transaction at a time (each waits for its
/// receipt before the next is signed, so no two share a nonce).
public enum Trader {
    public enum Phase { case signing, confirming }

    @discardableResult
    public static func run(_ api: Api, steps: [Api.Step], onPhase: (Phase, Api.Step) async -> Void = { _, _ in }) async throws -> String {
        guard let me = Vault.address else { throw Api.Failure(message: "Make your LiveBags wallet first") }
        var swapHash: String?
        for step in steps {
            await onPhase(.signing, step)
            let p = try await api.prepare(from: me, step: step)
            let tx = Evm.Tx1559(chainId: p.chainId, nonce: p.nonce, maxPriorityFeePerGas: p.maxPriorityFeePerGas, maxFeePerGas: p.maxFeePerGas,
                                gasLimit: p.gasLimit, to: step.to, value: step.value, data: step.data)
            let raw = try Vault.withKey { try Evm.signTx(tx, key: $0) }
            let hash = try await api.send(raw)
            await onPhase(.confirming, step)
            try await wait(api, hash)
            if step.kind == "swap" { swapHash = hash }
        }
        return swapHash ?? ""
    }

    private static func wait(_ api: Api, _ hash: String) async throws {
        for _ in 0..<60 {
            try await Task.sleep(nanoseconds: 1_200_000_000)
            if let r = try? await api.receipt(hash) {
                if r.status == "success" { return }
                if r.status == "reverted" { throw Api.Failure(message: "Base rejected the trade (the price moved past 3%). Nothing was swapped.") }
            }
        }
        throw Api.Failure(message: "Sent, but not confirmed yet: basescan.org/tx/\(hash)")
    }

    /// Sells a wallet bag through its Doppler pool, paying the ETH to the main wallet. Returns (ETH out, tx).
    public static func sell(_ api: Api, bag: Bag, onPhase: (Phase) async -> Void = { _ in }) async throws -> (Double, String) {
        guard let me = Vault.address else { throw Api.Failure(message: "No LiveBags wallet on this phone") }
        let held = try await api.holdings(me, tokens: [bag.token]).tokens.first?.balance ?? "0"
        let raw = Dec.min(Dec.raw(bag.amount, decimals: bag.decimals), held)
        if raw == "0" { throw Api.Failure(message: "Your LiveBags wallet doesn't hold any \(bag.symbol) any more") }
        let plan = try await api.trade(bag.token, side: "sell", amount: raw, wallet: me, recipient: Vault.payout)
        let tx = try await run(api, steps: plan.steps) { phase, step in if step.kind == "swap" { await onPhase(phase) } }
        return (Dec.amount(plan.quote.amountOut, decimals: 18), tx)
    }
}
