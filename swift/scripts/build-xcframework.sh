#!/usr/bin/env bash
# Builds Shared.xcframework for the MobileCore Swift package and prints its path relative to the repository
# root, the form MOBILE_CORE_XCFRAMEWORK_PATH takes (SwiftPM binary target paths must be relative).
#
# usage: build-xcframework.sh [--release] [--simulator-only] [gradle arguments...]
#
#   --release         Build the release framework (the default is debug).
#   --simulator-only  Build only the iosSimulatorArm64 slice, which skips linking the device binary. Enough for
#                     the Swift tests; CI uses it.
#
# Gradle's output goes to stderr, so the path is all that stdout holds:
#   MOBILE_CORE_XCFRAMEWORK_PATH="$(swift/scripts/build-xcframework.sh --simulator-only)" swift/scripts/test.sh
set -euo pipefail

cd "$(dirname "$0")/../.."

configuration=debug
simulator_only=false
gradle_args=()
for argument in "$@"; do
  case "$argument" in
    --release) configuration=release ;;
    --simulator-only) simulator_only=true ;;
    *) gradle_args+=("$argument") ;;
  esac
done
Configuration="$(tr '[:lower:]' '[:upper:]' <<< "${configuration:0:1}")${configuration:1}"

if [[ "$simulator_only" == true ]]; then
  output="umbrella/build/XCFrameworks/${configuration}-simulator/Shared.xcframework"
  ./gradlew ":umbrella:link${Configuration}FrameworkIosSimulatorArm64" ${gradle_args[@]+"${gradle_args[@]}"} >&2
  rm -rf "$output"
  xcrun xcodebuild -create-xcframework \
    -framework "umbrella/build/bin/iosSimulatorArm64/${configuration}Framework/Shared.framework" \
    -output "$output" >&2
else
  output="umbrella/build/XCFrameworks/${configuration}/Shared.xcframework"
  ./gradlew ":umbrella:assembleShared${Configuration}XCFramework" ${gradle_args[@]+"${gradle_args[@]}"} >&2
fi

test -d "$output" || { echo "Expected ${output} after the build" >&2; exit 1; }
echo "$output"
