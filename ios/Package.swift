// swift-tools-version: 6.0
import Foundation
import PackageDescription

// ZevCore builds and tests on Linux. The app and the keyboard need the iOS SDK, which xtool takes from Xcode.
// Speech without the internet needs the library that `sh ios/native.sh` makes; without it the app is built as before.
// ZEV_ASR_LIB: the folder of the same library for this computer, to test the real recogniser (Tests/ZevNearTests).
let here = Context.packageDirectory, test = Context.environment["ZEV_ASR_LIB"]
let library = test ?? (FileManager.default.fileExists(atPath: here + "/Native/iphoneos/libzev_asr.a") ? here + "/Native/iphoneos" : nil)
let near: [Target.Dependency] = library == nil ? [] : ["ZevNear"]
let package = Package(
    name: "ZevVoice",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "ZevVoice", targets: ["ZevVoice"]),
        .library(name: "ZevKeyboard", targets: ["ZevKeyboard"]),
    ],
    targets: [
        .target(name: "ZevCore"),
        .target(name: "ZevVoice", dependencies: ["ZevCore"] + near),
        .target(name: "ZevKeyboard", dependencies: ["ZevCore"]),
        .testTarget(name: "ZevCoreTests", dependencies: ["ZevCore"]),
    ] + (library.map { [
        .target(name: "ZevASR", publicHeadersPath: "include", linkerSettings: [.unsafeFlags(["-L" + $0]), .linkedLibrary("zev_asr")]),
        .target(name: "ZevNear", dependencies: ["ZevCore", "ZevASR"]),
    ] } ?? []) + (test == nil ? [] : [.testTarget(name: "ZevNearTests", dependencies: ["ZevCore", "ZevNear"])]),
    swiftLanguageModes: [.v5]
)
