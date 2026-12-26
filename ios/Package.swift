// swift-tools-version: 6.0
import PackageDescription

// ZevCore builds and tests on Linux. The app and the keyboard need the iOS SDK, which xtool takes from Xcode.
let package = Package(
    name: "ZevVoice",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "ZevVoice", targets: ["ZevVoice"]),
        .library(name: "ZevKeyboard", targets: ["ZevKeyboard"]),
    ],
    targets: [
        .target(name: "ZevCore"),
        .target(name: "ZevVoice", dependencies: ["ZevCore"]),
        .target(name: "ZevKeyboard", dependencies: ["ZevCore"]),
        .testTarget(name: "ZevCoreTests", dependencies: ["ZevCore"]),
    ],
    swiftLanguageModes: [.v5]
)
