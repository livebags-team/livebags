# LiveBags for Doppler on iPhone

A bag on the iPhone lock screen (Live Activity) with Bagsy as the sell button. The button runs an App
Intent (`LiveActivityIntent`) in the app's process while the phone stays locked: the first tap arms it,
a second within 6 seconds signs the sale with the LiveBags wallet key (Keychain, readable after first
unlock, never synced) and sends it through the token's Doppler pool on Base, with the ETH paid to the
main wallet. With "Face ID to sell" on, iOS asks for Face ID first (`authenticationPolicy`).

What needs Castle's Apple developer account:
- Installing on a real iPhone (signing, App Group `group.com.castlemints.livebags.doppler`).
- Live prices on the lock screen while the app is in the background: iOS only updates a Live Activity
  from the background by push (APNs). Without it the card refreshes while the app is open and goes stale after.

Build: `cd doppler-ios && xcodegen generate && open LiveBags.xcodeproj`. CI builds it for the simulator
and runs the core tests (`swift test` in `Core`), which check the phone's signatures against viem.
