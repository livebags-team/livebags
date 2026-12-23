import AppIntents
import LiveBagsCore

/// Bagsy's button on the lock screen. LiveActivityIntent runs in the app's process with the phone still
/// locked; no app opens and nothing asks to unlock.
struct TapBagsyIntent: LiveActivityIntent {
    static var title: LocalizedStringResource = "Tap Bagsy"
    static var description = IntentDescription("Arms the bag, then sells it through its Doppler pool on the second tap.")
    static var openAppWhenRun = false

    @Parameter(title: "Bag") var bagId: String

    init() {}
    init(bagId: String) { self.bagId = bagId }

    func perform() async throws -> some IntentResult {
        await LockScreenSale.tap(bagId: bagId)
        return .result()
    }
}

/// The same button with "Face ID to sell" on: iOS asks for Face ID (or the passcode) before it runs.
struct TapBagsySecureIntent: LiveActivityIntent {
    static var title: LocalizedStringResource = "Tap Bagsy (Face ID)"
    static var openAppWhenRun = false
    static var authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication

    @Parameter(title: "Bag") var bagId: String

    init() {}
    init(bagId: String) { self.bagId = bagId }

    func perform() async throws -> some IntentResult {
        await LockScreenSale.tap(bagId: bagId)
        return .result()
    }
}
