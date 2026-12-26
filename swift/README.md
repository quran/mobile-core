# MobileCore Swift package

The Swift package of [mobile-core](../README.md): it wraps the `Shared` XCFramework that this repository's Kotlin
Multiplatform code builds (authentication, local storage and sync for Quran apps) in a Swift-only API. Apps
`import MobileCore` and never see a Kotlin type. `Package.swift` is at the repository root; the Swift code is here,
in `swift/`.

## Installation

Add the package with Swift Package Manager (iOS 15 or later, `swift-tools-version` 6.1):

```swift
dependencies: [
  .package(url: "https://github.com/quran/mobile-core.git", .upToNextMinor(from: "0.2.0")),
],
```

Releases before 1.0 can break the API in a minor version, hence `.upToNextMinor`. The package is versioned with
the rest of mobile-core: Swift package 0.2.0 ships the Kotlin code of mobile-core 0.2.0.

| Product | Use |
| --- | --- |
| `MobileCore` | The API for apps: the graph, data and auth services, logging, and their Swift types. |
| `MobileCoreTestSupport` | A real MobileCore database for tests. It imports XCTest, so link it from test targets only. |

```swift
.target(name: "App", dependencies: [.product(name: "MobileCore", package: "mobile-core")]),
.testTarget(name: "AppTests", dependencies: [.product(name: "MobileCoreTestSupport", package: "mobile-core")]),
```

Before 0.2.0 this package was [quran/mobile-sync-spm](https://github.com/quran/mobile-sync-spm), with the
`MobileSync` and `MobileSyncTestSupport` products. Its Swift types keep their `MobileSync` names for now.

## Usage

```swift
import MobileCore

struct PrintLogSink: MobileSyncLogSink {
  func log(severity: MobileSyncLogSeverity, tag: String, message: String) {
    print("[\(tag)] \(message)")
  }
}

// Configure logging before creating the graph to capture startup. Logs hold no user content unless
// `detail: .full` is passed for a private recording (see MobileSyncLogDetail).
MobileSyncLogging.configure(sink: PrintLogSink(), minSeverity: .info)

// The process-wide graph. Later calls return the same graph; in debug builds, different arguments assert.
// A blank clientID keeps data local and makes sign-in unavailable.
let graph = MobileSyncGraph.shared(environment: .production, clientID: "<client ID>")

// Open the database up front to handle failures; otherwise the first service access crashes on failure.
do {
  try MobileSyncGraph.openDatabase()
} catch MobileSyncDatabaseError.storageFull {
  // The disk is full.
} catch {
  // MobileSyncDatabaseError.openFailed
}
```

Reading and writing user data:

```swift
let data = graph.dataService

try await data.createNote(body: "Reflection", startSura: 2, startAyah: 255, endSura: 2, endAyah: 257)
let collection = try await data.createCollection(named: "Study")
_ = try await data.addAyahBookmarkToCollection(collectionID: collection.id, sura: 2, ayah: 255)
_ = try await data.setAyahHighlight(sura: 1, ayah: 1, color: .yellow)
_ = try await data.setAyahReadingBookmark(slot: .teal, sura: 18, ayah: 10)
_ = try await data.setPageReadingBookmark(slot: .orange, page: 537, mushaf: .indopak15Lines)

// Each sequence yields the latest values after every change. Cancelling its task, breaking out of the
// loop or taking `.first` stops it.
for try await notes in data.notesSequence() {
  print(notes.map(\.body))
}
let notes = try await data.notesSequence().first { _ in true } // The current notes.
// A cancelled task ends the sequence (`nil`) rather than throwing, so check for it after `.first`.
try Task.checkCancellation()
```

Page reading bookmarks take the `MobileSyncMushaf` the app shows: `.madani1405`, `.madani1440` (604 pages each),
`.indopak15Lines`, numbered 2…611 as the apps number it (page 1 is the cover), `.shemerly` (521 pages), or the
riwayat `.warsh` and `.qaloun` (604 pages each), whose pages map to no other mushaf. `readingBookmarksSequence(mushaf:)`
and `renameReadingBookmark(slot:name:mushaf:)` return page bookmarks as pages of that mushaf, mapped from whichever
mushaf they were set in, here or on Quran.com; a page it can't show comes back `.unplaced`. Setting a page the
mushaf doesn't have throws `MobileSyncDataError.invalidArgument`, and importing one skips it.

The sequence yields a `MobileSyncReadingBookmarks`, a value that never changes and answers what both apps ask:

```swift
for try await bookmarks in data.readingBookmarksSequence(mushaf: .madani1440) {
  bookmarks.enabled // The ones to show, as teal, red, orange. An empty teal when none has a name or a place.
  bookmarks.slotsToAdd // The colors a new one can take. Empty: all three are in use.
  bookmarks.suggested(pages: [100], lastUsed: .red) // The one a button on page 100 acts on.
  bookmarks.suggested(sura: 2, ayah: 255, lastUsed: nil) // The one a button on 2:255 acts on.
  bookmarks.all // All three, the empty ones included.
}
```

A page bookmark is already there only for its page, and an ayah bookmark only for its ayah; one elsewhere on the page
counts for the nearby guess. The app remembers the last one used and passes it in. `replacing(_:)` gives a copy with
one bookmark changed, to draw a change before it's saved.

`addReadingBookmark(slot:name:place:)` saves a new one's name and place in one write, and throws
`MobileSyncReadingBookmarkInUseError` when a sync took the color first. `deleteReadingBookmark(slot:)` empties both in
one write; `clearReadingBookmark(slot:)` keeps the name.

`MobileSyncDataService` also covers updating and deleting notes and collections, removing collection bookmarks
and highlights, adding, renaming, clearing and deleting reading bookmarks, adding and updating reading sessions, and importing local
data (`importData(_:deleteExisting:trackHistory:)`). Calls that create, add, set, update, rename or clear take a
`timestamp` that defaults to now. Calls throw `CancellationError`,
`MobileSyncTextLengthLimitError`, the collection errors (`MobileSyncReadOnlyCollectionError`,
`MobileSyncDuplicateCollectionNameError`, `MobileSyncReservedCollectionNameError`) documented on each
collection write, `MobileSyncReadingBookmarkInUseError`, or `MobileSyncDataError`.

Sync activity, for a "Sync now" button, "Last synced", a sync log, or a sign-out warning:

```swift
data.triggerSync(immediately: true) // "Sync now". Without a signed-in user, nothing syncs.

// Pull-to-refresh (in `.refreshable`): the same sync, waited for.
if case .ended(let run) = try await data.syncNow(), run.result == .failed {
  print("Sync failed: \(run.error?.message ?? "")")
}
data.syncOnForeground() // On each return from the background (not at launch); the run's trigger is .foreground.

// "Last synced": the newest succeeded run. The history is stored, unlike the status.
let observation = Task {
  for try await runs in data.syncHistorySequence() {
    let lastSynced = runs.first { $0.result == .succeeded }?.endedAt
    print(lastSynced.map { "Last synced \($0)" } ?? "Never synced")
  }
}
observation.cancel() // Stops observing.

// The sign-out warning: how many items have changes the server doesn't have yet, which signing out deletes:
// `pending` ones the next sync sends and `held` ones that don't sync until fixed.
let unsynced = try await data.unsyncedItemsSequence().first { _ in true }
```

`syncStatusSequence()` is for a live spinner or error: `MobileSyncStatus` isn't stored, so it is `.idle` after launch
and has no time while `.syncing`. Between a failed attempt and its retry it is `.retrying`, with the error and when the
retry starts; a "Sync now" then runs at once. `syncNow()` runs that sync and waits for it (a sync already running
finishes first; calls made before the next one starts share it), returning a `MobileSyncNowResult`: `.ended`,
`.retrying`, `.signedOut` or `.unavailable`. Cancelling the task stops only the wait. `syncHistorySequence()` yields the newest sync runs (`MobileSyncRun`:
trigger, result, counts and any `MobileSyncRunError`), `heldItemsSequence()` the items that don't sync
(`MobileSyncHeldItem`: why, and the held item one waits on as a `MobileSyncHeldItem.Blocker`, which waits on nothing
itself), and `unsyncedItemsSequence()` the pending and held counts (`MobileSyncUnsyncedItemCounts`) after every change.

Signing in, which also syncs the user's data with Quran.com:

```swift
let auth = graph.authService

// Restores the stored session; returns whether the user is signed in.
if try await !auth.refreshAuthentication() {
  // Always asks for credentials again, on a sign-in page in the app's language.
  try await auth.login(uiLocales: Array(Bundle.main.preferredLocalizations.prefix(1)))
}
let headers = try await auth.authenticationHeaders() // For your own Quran.com requests.

try await auth.logout() // Also clears local data.

// Yields the signed-in user now and after every change, such as a name or photo changed on Quran.com or a
// token refresh that updates the profile. At launch the first user waits until the stored session is read from
// disk, not for its token refresh. nil means no profile: signed out, signing in, or a session stored before
// MobileSync kept the profile; check `auth.isLoggedIn` to tell them apart.
let observation = Task {
  for try await user in auth.loggedInUserUpdates {
    print(user?.name ?? "No profile")
  }
}
observation.cancel() // Stops observing.

// After the user may have edited their profile on Quran.com, such as when the account page you opened closes:
try await data.refreshProfile()
```

MobileSync fetches the user's Quran.com profile during the sign-in's sync, about once a day during a sync, and at once
during a manual sync ("Sync now", `triggerSync(immediately: true)`; the sync doesn't wait for it), so
`loggedInUserUpdates` follows a name or photo changed on the web. `refreshProfile()` fetches it now; it does
nothing without a signed-in user, and throws `MobileSyncDataError` when the fetch fails, which keeps the user and the
session.

Auth calls throw `MobileSyncAuthenticationError`.

## Testing with MobileCoreTestSupport

`MobileSyncTestDatabase.shared` is the real MobileSync database in a file only the test process uses, with
local data only (no sign-in). It is closed and deleted when the test bundle finishes.

```swift
import MobileCore
import MobileCoreTestSupport
import XCTest

final class NotesTests: XCTestCase {
  private let database = MobileSyncTestDatabase.shared

  override func setUp() async throws {
    try await super.setUp()
    try await database.reset() // Clears user data; tracked import history survives.
  }

  func testCreatesNote() async throws {
    try await database.quranDataService.createNote(
      body: "Reflection", startSura: 2, startAyah: 1, endSura: 2, endAyah: 5)
    // Read it back through database.quranDataService.notesSequence().
  }
}
```

`MobileSyncTestDatabase` creates the process-wide graph with its own database file, so the test process must
not call `MobileSyncGraph.shared` or `MobileSyncGraph.openDatabase()` itself (for example from a host app); in
debug builds either call trips an assertion.

## Development

Run the tests the way CI does (`.github/workflows/ci.yml`). The product schemes have no test action, so
`swift/scripts/test.sh` runs the `MobileCore-Package` scheme on an iPhone simulator, preferring one whose iOS version
matches the SDK's. Between releases, `Package.swift` names the last release's XCFramework while the Kotlin code
has moved on, so test against one built from your checkout (from the repository root):

```bash
export MOBILE_CORE_XCFRAMEWORK_PATH="$(swift/scripts/build-xcframework.sh --simulator-only)"
swift/scripts/test.sh
```

`build-xcframework.sh` prints the path relative to the repository root, the only form SwiftPM accepts. Without
`--simulator-only` it builds the full XCFramework (device and simulator); `--release` builds the release one.
Xcode reads the variable when it launches, so quit it, then start it with the variable set to use the local
binary there:

```bash
open -a Xcode --env MOBILE_CORE_XCFRAMEWORK_PATH="$MOBILE_CORE_XCFRAMEWORK_PATH" .
```

The KMP-NativeCoroutines version pinned in `Package.swift` must match `native-coroutines` in
`gradle/libs.versions.toml`, since the Swift package and the Kotlin plugin that builds `Shared` are two halves of
one library. CI checks it with `swift/scripts/check-native-coroutines.sh`, which also runs locally (`--update` sets
the pin instead of failing).

## Releasing

The Swift package is released with the rest of mobile-core by the `Release` workflow; see "Releases" in the
[repository README](../README.md#releases).
