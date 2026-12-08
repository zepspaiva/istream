#!/bin/bash
# Builds an unsigned Couchwire.ipa for SideStore (or AltStore), which signs it on the iPhone with your Apple ID.
#   cd ios && ./scripts/build-ipa.sh      ->  ios/build/Couchwire.ipa
# Needs Xcode and XcodeGen. No team id or certificate needed: nothing is signed here.
set -euo pipefail
cd "$(dirname "$0")/.."

BUILD=build
ARCHIVE="$BUILD/Couchwire.xcarchive"
rm -rf "$BUILD/Payload" "$ARCHIVE" "$BUILD/Couchwire.ipa"
mkdir -p "$BUILD"

xcodegen --quiet

xcodebuild archive \
  -project Couchwire.xcodeproj \
  -scheme Couchwire \
  -configuration Release \
  -destination 'generic/platform=iOS' \
  -archivePath "$ARCHIVE" \
  CODE_SIGNING_ALLOWED=NO \
  CODE_SIGNING_REQUIRED=NO \
  CODE_SIGN_IDENTITY="" \
  | (command -v xcbeautify >/dev/null && xcbeautify || cat)

APP="$ARCHIVE/Products/Applications/Couchwire.app"
[ -d "$APP" ] || { echo "No Couchwire.app in the archive; see the build log above." >&2; exit 1; }
[ -d "$APP/PlugIns/CouchwireWidgets.appex" ] || echo "Warning: the Live Activity extension is missing from the app." >&2

mkdir -p "$BUILD/Payload"
cp -R "$APP" "$BUILD/Payload/"
(cd "$BUILD" && zip -qry Couchwire.ipa Payload)
rm -rf "$BUILD/Payload"

echo "Done: ios/$BUILD/Couchwire.ipa ($(du -h "$BUILD/Couchwire.ipa" | cut -f1))"
echo "AirDrop it to the iPhone (Save to Files), then SideStore > My Apps > + and pick it."
