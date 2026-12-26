#!/usr/bin/env bash
# Build from a clean checkout and require the same signing certificate as the public beta.
set -euo pipefail
cd "$(dirname "$0")/.."
repo=Harshit-sehgal/Podstem
case "${1:-}" in
  ""|--publish) ;;
  *) echo "Usage: bash tools/release-beta.sh [--publish]" >&2; exit 2 ;;
esac
if [[ ! -f android/local.properties ]]; then
    echo "Configure release signing in android/local.properties first." >&2
    exit 1
fi
if [[ -n "$(git status --porcelain)" ]]; then
    echo "Use a clean checkout for releases." >&2
    exit 1
fi
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
signer=$(command -v apksigner || true)
if [[ -z "$signer" && -d "$sdk/build-tools" ]]; then
    signer=$(find "$sdk/build-tools" -name apksigner -type f | sort -V | tail -1)
fi
[[ -x "$signer" ]] || { echo "Set ANDROID_HOME or add apksigner to PATH." >&2; exit 1; }
commit=$(git rev-parse HEAD)
if [[ "$commit" != "$(gh api "repos/$repo/commits/main" --jq .sha)" ]]; then
    echo "Check out the latest public main commit before building." >&2
    exit 1
fi
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
gh release download v1.0.0-beta.1 -R "$repo" -p 'Podstem-1.0.0-beta.1.apk' -O "$tmp/reference.apk"
digest() { shasum -a 256 "$1" | awk '{print $1}'; }
[[ "$(digest "$tmp/reference.apk")" == 0bca190e4ab6025bc76ca207800ac8d2ef2dce26e7ffcafd65742081c29baeb6 ]] ||
    { echo "Unexpected reference APK." >&2; exit 1; }
certificate() {
    "$signer" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'
}
reference=$(certificate "$tmp/reference.apk")
[[ -n "$reference" ]] || { echo "No reference certificate." >&2; exit 1; }
version=$(cd android && ./gradlew -q printAppVersion | sed -n 's/^VERSION_NAME=//p')
[[ "$version" == 1.0.0-beta.2 ]] || { echo "Expected beta 2." >&2; exit 1; }
(cd android && ./gradlew :app:testFossDebugUnitTest :core:testDebugUnitTest :app:lintVitalFossRelease :app:assembleFossRelease)
apk=android/app/build/outputs/apk/foss/release/app-foss-release.apk
actual=$(certificate "$apk")
[[ "$actual" == "$reference" ]] || { echo "Signature mismatch. Use the original release key." >&2; exit 1; }
mkdir -p release
file="Podstem-$version.apk"
cp "$apk" "release/$file"
(cd release && shasum -a 256 "$file" > "$file.sha256")
echo "Verified release/$file"
if [[ "${1:-}" == --publish ]]; then
    gh release create "v$version" -R "$repo" --target "$commit" --prerelease \
        --title "Podstem 1.0.0 beta 2" --notes-file docs/beta-2.md \
        "release/$file" "release/$file.sha256"
fi
