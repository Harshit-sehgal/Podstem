#!/usr/bin/env bash
# Only use the pinned Git copy. Release asset requests affect public download counts.
set -euo pipefail
apk=${1:?Specify a destination APK}
commit=df1e391b3d31de706f4e4345667af6501f1eddb0
expected=0bca190e4ab6025bc76ca207800ac8d2ef2dce26e7ffcafd65742081c29baeb6

verify() {
    [[ "$(shasum -a 256 "$1" | awk '{print $1}')" == "$expected" ]] ||
        { echo "Unexpected beta 1 APK checksum." >&2; exit 1; }
}

if [[ -f "$apk" ]]; then
    verify "$apk"
    echo "Verified cached beta 1 APK."
else
    tmp=$(mktemp "$apk.XXXXXX")
    trap 'rm -f "$tmp"' EXIT
    curl --disable --fail --silent --show-error --retry 3 --max-time 90 \
        "https://raw.githubusercontent.com/Harshit-sehgal/Podstem/$commit/Podstem-1.0.0-beta.1.apk" -o "$tmp"
    verify "$tmp"
    mv "$tmp" "$apk"
    echo "Verified beta 1 APK from the pinned Git copy."
fi
