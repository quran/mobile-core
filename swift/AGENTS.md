# AGENTS.md

Guidance for coding agents working on the MobileCore Swift package (`swift/` and the root `Package.swift`).
The repository's [AGENTS.md](../AGENTS.md) covers the Kotlin side. Use `README.md` here as the source of truth
for the package's public setup and usage docs.

## Snapshot

The MobileCore Swift package ships this repository's `Shared` XCFramework to iOS apps behind a Swift-only API.
Before 0.2.0 it was quran/mobile-sync-spm (products `MobileSync` and `MobileSyncTestSupport`).

- `Package.swift` (repository root): the `Shared` binary target, downloaded from this repository's GitHub
  release named by `remoteVersion` and verified with `remoteChecksum`, or built locally when
  `MOBILE_CORE_XCFRAMEWORK_PATH` is set; plus KMP-NativeCoroutines (`KMPNativeCoroutinesAsync`).
- `swift/Sources/MobileCore` (product `MobileCore`): the public API. `MobileSyncGraph` creates the process-wide
  graph and opens the database; it hands out `MobileSyncDataService` and `MobileSyncAuthService`.
  `MobileSyncLogging` routes logs. The rest are Swift value types and errors. The types keep their `MobileSync`
  names for now.
  `MushafGlyphPages` reads and lays out pages drawn with glyph fonts, wrapping `:mushaf`.
- `swift/Sources/MobileCoreTestSupport` (product `MobileCoreTestSupport`): `MobileSyncTestDatabase.shared`, the
  real database in a per-process file that is deleted when the test bundle finishes. It imports XCTest, so
  only test targets may link it.
- `swift/Tests/MobileCoreTests`: unit tests for the Kotlin mapping and integration tests through the public API.
- `swift/Tests/MobileCoreDeleteDatabaseTests`: deleting the database stops the process-wide graph, so this runs
  in its own test bundle.

## Rules

- Swift-only API: consumers `import MobileCore` and never `import Shared` or name a Kotlin type. `swift/Sources/`
  imports `Shared` and `KMPNativeCoroutinesAsync` with `internal import`. When an app needs Kotlin API that
  isn't wrapped yet, add the Swift wrapper here (value type, enum, error mapping, async function or
  `MobileSyncAsyncSequence`) instead of exposing the Kotlin type.
- A Kotlin API change and the Swift wrapper changes it needs land in the same PR; CI builds the XCFramework
  from the PR and runs the Swift tests against it.
- `package` declarations (`databaseName`, `deleteDatabase()`) exist for `MobileCoreTestSupport`; keep them
  out of the public API.
- Never edit `remoteVersion` or `remoteChecksum` by hand; the Release workflow writes them in the release commit.
- The KMP-NativeCoroutines `exact:` version in `Package.swift` must equal `native-coroutines` in
  `gradle/libs.versions.toml`: the Swift package and the Kotlin plugin are two halves of one library, and a
  mismatch leaks collectors. Change both in one PR (`swift/scripts/check-native-coroutines.sh --update` sets the
  Swift pin); CI checks them.

## Commands

From the repository root. Run the tests as CI does (`.github/workflows/ci.yml`, macos-26 with Xcode 26.2):
build a simulator-only XCFramework from the checkout, then run `swift/scripts/test.sh` against it. The script
picks an iPhone simulator on the runtime that matches the SDK, falling back to any iPhone, and runs
`xcodebuild build test` on the `MobileCore-Package` scheme, which builds and tests every target (the product
schemes have no test action). Extra arguments go to `xcodebuild`.

```bash
export MOBILE_CORE_XCFRAMEWORK_PATH="$(swift/scripts/build-xcframework.sh --simulator-only)"
swift/scripts/test.sh
```

`MOBILE_CORE_XCFRAMEWORK_PATH` must be relative to the repository root (SwiftPM rejects absolute paths); unset or
blank means the released binary that `remoteVersion` names, which lags the Kotlin code between releases.

## Releasing

There is no separate Swift release. The repository's `Release` workflow builds the XCFramework, runs these
tests against it, and writes `remoteVersion` and `remoteChecksum` into the release commit it tags; see
"Releases" in the repository README. A Swift-only change ships in the next mobile-core release.
