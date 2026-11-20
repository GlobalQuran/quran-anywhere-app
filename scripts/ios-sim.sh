#!/bin/bash
# Build the iOS app for a simulator, install and launch it, and print what the page logs.  Usage: scripts/ios-sim.sh "<simulator name or id>"
set -e
cd "$(dirname "$0")/.."
SIM="${1:-iPhone 17}"
npm run cap:sync >/dev/null
DD="${DD:-/tmp/gq-app-dd}"
xcodebuild -project ios/App/App.xcodeproj -scheme App -configuration Debug -destination "platform=iOS Simulator,name=$SIM" -derivedDataPath "$DD" build CODE_SIGNING_ALLOWED=NO 2>&1 | grep -E "error:|BUILD" | tail -5
xcrun simctl terminate "$SIM" com.globalquran.app 2>/dev/null || true
xcrun simctl install "$SIM" "$DD/Build/Products/Debug-iphonesimulator/App.app"
xcrun simctl launch --console-pty "$SIM" com.globalquran.app 2>&1 | head -${LINES_MAX:-40}
