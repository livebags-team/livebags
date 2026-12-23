// swift-tools-version: 5.9
// LiveBags for Doppler on iPhone: the shared core (wallet signing, Doppler API, bag model).
import PackageDescription

let package = Package(
    name: "LiveBagsCore",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [.library(name: "LiveBagsCore", targets: ["LiveBagsCore"])],
    dependencies: [
        // libsecp256k1 (Bitcoin Core's C library) for secp256k1 signing; pinned, C API only.
        .package(url: "https://github.com/21-DOT-DEV/swift-secp256k1", exact: "0.21.1"),
    ],
    targets: [
        .target(name: "LiveBagsCore", dependencies: [.product(name: "libsecp256k1", package: "swift-secp256k1")]),
        .testTarget(name: "LiveBagsCoreTests", dependencies: ["LiveBagsCore"]),
    ]
)
