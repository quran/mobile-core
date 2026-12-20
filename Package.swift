// swift-tools-version: 6.1
import Foundation
import PackageDescription

let packageName = "MobileCore"
let binaryTargetName = "Shared"
let shimTargetName = "MobileCore"
let shimProductName = "MobileCore"
let testSupportTargetName = "MobileCoreTestSupport"

let localBinaryPath = ProcessInfo.processInfo.environment["MOBILE_CORE_XCFRAMEWORK_PATH"]?
  .trimmingCharacters(in: .whitespacesAndNewlines)
// The Release workflow sets these two in each release commit; between releases they name the last release.
let remoteVersion = "0.2.0"
let remoteChecksum = "9f15b3aef5ed910b8c401f38567f2bf87ffce55005b524db50a4013581ce770a"

let binaryTarget: Target = {
  if let localBinaryPath, !localBinaryPath.isEmpty {
    return .binaryTarget(
      name: binaryTargetName,
      path: localBinaryPath
    )
  } else {
    return .binaryTarget(
      name: binaryTargetName,
      url:
        "https://github.com/quran/mobile-core/releases/download/v\(remoteVersion)/\(binaryTargetName)-\(remoteVersion).xcframework.zip",
      checksum: remoteChecksum
    )
  }
}()

let package = Package(
  name: packageName,
  platforms: [
    .iOS(.v15)
  ],
  products: [
    .library(
      name: shimProductName,
      targets: [shimTargetName]
    ),
    // Only test targets may link it: it imports XCTest.
    .library(
      name: testSupportTargetName,
      targets: [testSupportTargetName]
    ),
  ],
  dependencies: [
    .package(
      url: "https://github.com/rickclephas/KMP-NativeCoroutines.git",
      exact: "1.0.8"
    )
  ],
  targets: [
    binaryTarget,
    .target(
      name: shimTargetName,
      dependencies: [
        .target(name: binaryTargetName),
        .product(name: "KMPNativeCoroutinesAsync", package: "KMP-NativeCoroutines"),
      ],
      path: "swift/Sources/\(shimTargetName)",
      linkerSettings: [
        .linkedLibrary("sqlite3")
      ]
    ),
    .target(
      name: testSupportTargetName,
      dependencies: [
        .target(name: shimTargetName)
      ],
      path: "swift/Sources/\(testSupportTargetName)"
    ),
    .testTarget(
      name: "MobileCoreTests",
      dependencies: [
        .target(name: shimTargetName),
        .target(name: testSupportTargetName),
        .product(name: "KMPNativeCoroutinesAsync", package: "KMP-NativeCoroutines"),
        .product(name: "KMPNativeCoroutinesCore", package: "KMP-NativeCoroutines"),
      ],
      path: "swift/Tests/MobileCoreTests"
    ),
    // Deleting the database stops the process-wide graph, so this runs in its own test process.
    .testTarget(
      name: "MobileCoreDeleteDatabaseTests",
      dependencies: [
        .target(name: shimTargetName)
      ],
      path: "swift/Tests/MobileCoreDeleteDatabaseTests"
    ),
  ]
)
