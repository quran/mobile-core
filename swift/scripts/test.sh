#!/usr/bin/env bash
# Builds and tests every target of the MobileCore Swift package on an iPhone simulator, as CI and the Release
# workflow do. Set MOBILE_CORE_XCFRAMEWORK_PATH to test against a local Shared.xcframework (see README.md).
# Extra arguments go to xcodebuild.
set -euo pipefail

# Package.swift is at the repository root.
cd "$(dirname "$0")/../.."

# Prefer an iPhone on the simulator runtime that matches the SDK (iOS-26-2 for Xcode 26.2), then any iPhone.
sdk_runtime="iOS-$(xcrun --sdk iphonesimulator --show-sdk-version | tr . -)"
simulator_id="$(
  xcrun simctl list devices available --json |
    python3 -c 'import json, sys
runtime = sys.argv[1]
devices = [(key, device) for key, group in json.load(sys.stdin)["devices"].items() for device in group if device.get("isAvailable") and device["name"].startswith("iPhone")]
matching = [device for key, device in devices if key.endswith("." + runtime)]
print((matching or [device for _, device in devices])[0]["udid"])' "$sdk_runtime"
)"
echo "SDK runtime ${sdk_runtime}; simulator ${simulator_id}:"
xcrun simctl list devices available | grep "${simulator_id}" || true

# The product schemes have no test action; MobileCore-Package builds and tests every target.
xcrun xcodebuild \
  -scheme MobileCore-Package \
  -sdk iphonesimulator \
  -destination "platform=iOS Simulator,id=${simulator_id}" \
  COMPILER_INDEX_STORE_ENABLE=NO \
  "$@" \
  build test
