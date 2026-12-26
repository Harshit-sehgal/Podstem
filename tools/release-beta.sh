#!/usr/bin/env bash
# Build a verified beta APK, then publish that exact artifact on a later invocation.
set -euo pipefail
cd "$(dirname "$0")/.."
repo=Harshit-sehgal/Podstem
mode=${1:-build}
case "$mode" in
  build|--publish) ;;
  *) echo "Usage: bash tools/release-beta.sh [--publish]" >&2; exit 2 ;;
esac
if [[ ! -f android/local.properties ]]; then
    echo "Configure release signing in android/local.properties first." >&2
    exit 1
fi
if [[ -n "$(git status --porcelain --untracked-files=all | sed '/^?? release\//d')" ]]; then
    echo "Use a clean checkout for releases (release/ may contain the verified artifact)." >&2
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
    echo "Check out the latest public main commit before building or publishing." >&2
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
file="Podstem-$version.apk"
apk="release/$file"
if [[ "$mode" == build ]]; then
    (cd android && ./gradlew clean :app:testFossDebugUnitTest :core:testDebugUnitTest :app:lintVitalFossRelease :app:assembleFossRelease)
    built=android/app/build/outputs/apk/foss/release/app-foss-release.apk
    actual=$(certificate "$built")
    [[ "$actual" == "$reference" ]] || { echo "Signature mismatch. Use the original release key." >&2; exit 1; }
    mkdir -p release
    cp "$built" "$apk"
    printf '%s\n' "$commit" > "release/$file.commit"
    (cd release && shasum -a 256 "$file" > "$file.sha256")
    echo "Verified release/$file for commit $commit"
else
    [[ -f "$apk" && -f "$apk.sha256" && -f "$apk.commit" ]] || {
        echo "Build and verify the release first with bash tools/release-beta.sh." >&2; exit 1;
    }
    [[ "$(cat "$apk.commit")" == "$commit" ]] || { echo "Verified artifact was built from a different commit." >&2; exit 1; }
    (cd release && shasum -a 256 -c "$file.sha256")
    actual=$(certificate "$apk")
    [[ "$actual" == "$reference" ]] || { echo "Signature mismatch. Use the original release key." >&2; exit 1; }
    if gh release view "v$version" -R "$repo" >/dev/null 2>&1; then
        echo "Release v$version already exists." >&2
        exit 1
    fi
    gh release create "v$version" -R "$repo" --target "$commit" --prerelease \
        --title "Podstem 1.0.0 beta 2" --notes-file docs/beta-2.md \
        "$apk" "$apk.sha256"
fi
