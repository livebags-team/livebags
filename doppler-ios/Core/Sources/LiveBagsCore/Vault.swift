import Foundation
import Security

/// The LiveBags wallet on this iPhone: one Base key in the Keychain, readable after the first unlock
/// since boot ("AfterFirstUnlockThisDeviceOnly"), so a Live Activity button can sign a sale while the
/// phone is locked. It never syncs to iCloud and never leaves the device unless the user backs it up.
public enum Vault {
    private static let service = "com.castlemints.livebags.doppler.wallet"
    private static let account = "base-key"
    private static let d = UserDefaults(suiteName: "group.com.castlemints.livebags.doppler") ?? .standard

    public static var address: String? { d.string(forKey: "address") }
    public static var payout: String? {
        get { d.string(forKey: "payout") }
        set { d.set(newValue.map { Evm.checksum($0) }, forKey: "payout") }
    }
    public static var faceIDToSell: Bool {
        get { d.bool(forKey: "faceIDToSell") }
        set { d.set(newValue, forKey: "faceIDToSell") }
    }

    @discardableResult
    public static func ensure() throws -> String {
        if let a = address { return a }
        let key = Evm.newPrivateKey()
        let q: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: account,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly, kSecValueData as String: Data(key),
        ]
        SecItemDelete(q as CFDictionary)
        let st = SecItemAdd(q as CFDictionary, nil)
        guard st == errSecSuccess else { throw Api.Failure(message: "Keychain refused the wallet (\(st))") }
        let a = Evm.checksum(try Evm.address(key))
        d.set(a, forKey: "address")
        return a
    }

    public static func withKey<T>(_ body: ([UInt8]) throws -> T) throws -> T {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: account, kSecReturnData as String: true]
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data else {
            throw Api.Failure(message: "The LiveBags wallet key isn't readable right now")
        }
        var key = [UInt8](data)
        defer { for i in key.indices { key[i] = 0 } }
        return try body(key)
    }

    public static func exportHex() throws -> String { try withKey { "0x" + Hex.encode($0) } }
}
