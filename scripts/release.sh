#!/usr/bin/env bash
# Builds the signed app and publishes it:
#  - private code repo: a release with Daybook-<version>.apk (history)
#  - public releases repo: Daybook.apk + version.json, which the app checks for in-app updates
# Usage: bash scripts/release.sh "What changed, in one or two short lines"
# Bump versionCode and versionName in app/build.gradle.kts first. Needs keystore.properties.
set -euo pipefail
cd "$(dirname "$0")/.."

NOTES="${1:?Give the release notes as the first argument}"
PRIVATE_REPO="gnelson1028/daybook"
PUBLIC_REPO="gnelson1028/daybook-releases"

[ -f keystore.properties ] || { echo "keystore.properties missing: the update must be signed with the same key"; exit 1; }
CODE=$(grep -oP 'versionCode = \K\d+' app/build.gradle.kts)
NAME=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)
TAG="v$NAME"

if gh release view "$TAG" -R "$PUBLIC_REPO" >/dev/null 2>&1; then
  echo "$TAG is already published. Bump versionCode/versionName first."; exit 1
fi

bash gradlew :app:assembleRelease -q
OUT=$(mktemp -d)
cp app/build/outputs/apk/release/app-release.apk "$OUT/Daybook.apk"
cp "$OUT/Daybook.apk" "$OUT/Daybook-$NAME.apk"
python3 -c 'import json,sys; print(json.dumps({"versionCode": int(sys.argv[1]), "versionName": sys.argv[2], "notes": sys.argv[3]}))' \
  "$CODE" "$NAME" "$NOTES" > "$OUT/version.json"

gh release view "$TAG" -R "$PRIVATE_REPO" >/dev/null 2>&1 ||
  gh release create "$TAG" "$OUT/Daybook-$NAME.apk" -R "$PRIVATE_REPO" --title "Daybook $NAME" --notes "$NOTES"
gh release create "$TAG" "$OUT/Daybook.apk" "$OUT/version.json" -R "$PUBLIC_REPO" --title "Daybook $NAME" --notes "$NOTES" --latest
rm -rf "$OUT"
echo "Published Daybook $NAME ($CODE)"
