#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
[[ "$(uname -s)-$(uname -m)" == Darwin-arm64 ]] || { echo "Requires an Apple Silicon Mac with Xcode" >&2; exit 1; }
./gradlew -PfolioIos=true :shared:linkDebugFrameworkIosSimulatorArm64
frameworks="$PWD/shared/build/bin/iosSimulatorArm64/debugFramework"
app="$PWD/build/ios/Folio.app"
mkdir -p "$app"
plutil -lint ios/Info.plist
cp ios/Info.plist "$app/"
xcrun --sdk iphonesimulator swiftc -parse-as-library -swift-version 5 -target arm64-apple-ios16.0-simulator \
  -sdk "$(xcrun --sdk iphonesimulator --show-sdk-path)" \
  -F "$frameworks" -framework FolioShared -framework Metal -framework QuartzCore -lc++ \
  ios/Folio.swift -o "$app/Folio"
codesign --force --sign - "$app"
if [[ -n "${FOLIO_SIMULATOR_UDID:-}" ]]; then
  xcrun simctl install "$FOLIO_SIMULATOR_UDID" "$app"
  xcrun simctl launch "$FOLIO_SIMULATOR_UDID" io.folio.reader.preview
fi
