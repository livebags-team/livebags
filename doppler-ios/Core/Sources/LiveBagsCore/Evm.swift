import Foundation
import libsecp256k1

/// Just enough Ethereum for the LiveBags phone wallet: keys, addresses, RLP and EIP-1559 signing.
/// Signing uses libsecp256k1 (RFC 6979 nonces, low s), so signatures match viem byte for byte.
public enum Evm {
    private static let ctx: OpaquePointer = secp256k1_context_create(UInt32(SECP256K1_CONTEXT_NONE))!

    public enum Failure: Error { case badKey, signFailed }

    public static func isValidKey(_ key: [UInt8]) -> Bool {
        key.count == 32 && key.withUnsafeBufferPointer { secp256k1_ec_seckey_verify(ctx, $0.baseAddress!) == 1 }
    }

    public static func newPrivateKey() -> [UInt8] {
        while true {
            var b = [UInt8](repeating: 0, count: 32)
            _ = SecRandomCopyBytes(kSecRandomDefault, 32, &b)
            if isValidKey(b) { return b }
        }
    }

    /// Lower-case 0x address of a private key.
    public static func address(_ key: [UInt8]) throws -> String {
        var pub = secp256k1_pubkey()
        guard key.count == 32, key.withUnsafeBufferPointer({ secp256k1_ec_pubkey_create(ctx, &pub, $0.baseAddress!) }) == 1 else { throw Failure.badKey }
        var out = [UInt8](repeating: 0, count: 65)
        var len = 65
        secp256k1_ec_pubkey_serialize(ctx, &out, &len, &pub, UInt32(SECP256K1_EC_UNCOMPRESSED))
        let h = Keccak.hash256(Array(out[1..<65]))
        return "0x" + Hex.encode(Array(h[12..<32]))
    }

    /// EIP-55 mixed-case form.
    public static func checksum(_ address: String) -> String {
        let lower = address.lowercased().replacingOccurrences(of: "0x", with: "")
        let h = Hex.encode(Keccak.hash256(Array(lower.utf8)))
        var out = "0x"
        for (c, hc) in zip(lower, h) {
            out.append(c.isLetter && Int(String(hc), radix: 16)! >= 8 ? Character(c.uppercased()) : c)
        }
        return out
    }

    public static func isAddress(_ s: String) -> Bool {
        s.range(of: "^0x[0-9a-fA-F]{40}$", options: .regularExpression) != nil
    }

    public struct Signature { public let r: [UInt8]; public let s: [UInt8]; public let yParity: Int }

    public static func sign(hash: [UInt8], key: [UInt8]) throws -> Signature {
        var sig = secp256k1_ecdsa_recoverable_signature()
        let ok = hash.withUnsafeBufferPointer { h in key.withUnsafeBufferPointer { k in
            secp256k1_ecdsa_sign_recoverable(ctx, &sig, h.baseAddress!, k.baseAddress!, nil, nil)
        } }
        guard ok == 1 else { throw Failure.signFailed }
        var out = [UInt8](repeating: 0, count: 64)
        var recid: Int32 = 0
        secp256k1_ecdsa_recoverable_signature_serialize_compact(ctx, &out, &recid, &sig)
        return Signature(r: Array(out[0..<32]), s: Array(out[32..<64]), yParity: Int(recid))
    }

    /// One EIP-1559 (type 2) transaction with an empty access list. Amounts are big-endian bytes.
    public struct Tx1559 {
        public var chainId: UInt64, nonce: UInt64
        public var maxPriorityFeePerGas: [UInt8], maxFeePerGas: [UInt8], gasLimit: [UInt8]
        public var to: String, value: [UInt8], data: [UInt8]
        public init(chainId: UInt64, nonce: UInt64, maxPriorityFeePerGas: String, maxFeePerGas: String, gasLimit: String, to: String, value: String, data: String) {
            self.chainId = chainId; self.nonce = nonce
            self.maxPriorityFeePerGas = Dec.toBytes(maxPriorityFeePerGas); self.maxFeePerGas = Dec.toBytes(maxFeePerGas)
            self.gasLimit = Dec.toBytes(gasLimit); self.to = to; self.value = Dec.toBytes(value); self.data = Hex.decode(data)
        }
    }

    private static func fields(_ t: Tx1559) -> [Rlp] {
        [.int(t.chainId), .int(t.nonce), .bytes(t.maxPriorityFeePerGas), .bytes(t.maxFeePerGas), .bytes(t.gasLimit),
         .bytes(Hex.decode(t.to)), .bytes(t.value), .bytes(t.data), .list([])]
    }

    public static func signingHash(_ t: Tx1559) -> [UInt8] { Keccak.hash256([0x02] + Rlp.list(fields(t)).encoded) }

    /// Signed, serialized transaction as 0x hex, ready for eth_sendRawTransaction.
    public static func signTx(_ t: Tx1559, key: [UInt8]) throws -> String {
        let sig = try sign(hash: signingHash(t), key: key)
        let all = fields(t) + [.int(UInt64(sig.yParity)), .bytes(Dec.strip(sig.r)), .bytes(Dec.strip(sig.s))]
        return "0x" + Hex.encode([0x02] + Rlp.list(all).encoded)
    }
}

public indirect enum Rlp {
    case bytes([UInt8])
    case list([Rlp])

    public static func int(_ v: UInt64) -> Rlp {
        var b = [UInt8]()
        var x = v
        while x > 0 { b.insert(UInt8(x & 0xff), at: 0); x >>= 8 }
        return .bytes(b)
    }

    public var encoded: [UInt8] {
        switch self {
        case .bytes(let v):
            if v.count == 1 && v[0] < 0x80 { return v }
            return Rlp.prefix(v.count, 0x80) + v
        case .list(let items):
            let body = items.flatMap { $0.encoded }
            return Rlp.prefix(body.count, 0xc0) + body
        }
    }

    private static func prefix(_ len: Int, _ offset: UInt8) -> [UInt8] {
        if len < 56 { return [offset + UInt8(len)] }
        var l = [UInt8]()
        var x = len
        while x > 0 { l.insert(UInt8(x & 0xff), at: 0); x >>= 8 }
        return [offset + 55 + UInt8(l.count)] + l
    }
}

public enum Hex {
    public static func encode(_ b: [UInt8]) -> String { b.map { String(format: "%02x", $0) }.joined() }
    public static func decode(_ s: String) -> [UInt8] {
        let h = s.hasPrefix("0x") ? String(s.dropFirst(2)) : s
        var out = [UInt8]()
        var i = h.startIndex
        while i < h.endIndex, let j = h.index(i, offsetBy: 2, limitedBy: h.endIndex) {
            out.append(UInt8(h[i..<j], radix: 16) ?? 0)
            i = j
        }
        return out
    }
}

/// Decimal strings (wei, base units) to minimal big-endian bytes, without a big-integer library.
public enum Dec {
    public static func toBytes(_ dec: String) -> [UInt8] {
        var digits = dec.compactMap { $0.wholeNumberValue }
        var out = [UInt8]()
        while !(digits.isEmpty || digits.allSatisfy { $0 == 0 }) {
            var rem = 0
            var next = [Int]()
            for d in digits {
                let cur = rem * 10 + d
                let q = cur / 256
                rem = cur % 256
                if !(next.isEmpty && q == 0) { next.append(q) }
            }
            out.insert(UInt8(rem), at: 0)
            digits = next
        }
        return out
    }

    public static func strip(_ b: [UInt8]) -> [UInt8] { Array(b.drop { $0 == 0 }) }

    /// Base-unit decimal string to a Double amount.
    public static func amount(_ raw: String, decimals: Int) -> Double {
        (Double(raw) ?? 0) / pow(10, Double(decimals))
    }

    /// Double amount to a base-unit decimal string, rounded down.
    public static func raw(_ amount: Double, decimals: Int) -> String {
        let d = Decimal(amount) * pow(Decimal(10), decimals)
        var r = Decimal(); var x = d
        NSDecimalRound(&r, &x, 0, .down)
        return NSDecimalNumber(decimal: r).stringValue
    }

    /// The smaller of two decimal strings.
    public static func min(_ a: String, _ b: String) -> String {
        let x = a.drop { $0 == "0" }, y = b.drop { $0 == "0" }
        if x.count != y.count { return x.count < y.count ? (x.isEmpty ? "0" : String(x)) : (y.isEmpty ? "0" : String(y)) }
        let m = x < y ? x : y
        return m.isEmpty ? "0" : String(m)
    }
}
