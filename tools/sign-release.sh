#!/usr/bin/env bash
# Builds FGRadio and signs it with the owner's key (kept OUTSIDE this public repo).
# Usage: tools/sign-release.sh [key folder, default ~/fgradio-keys]  -> FGRadio-<version>.apk
# The key folder holds fgradio-release.jks, old-debug.keystore, lineage.bin and keystore.properties.
# Signed with key rotation: old phones see the old key (v2), Android 9+ sees the new key + proof it replaced the old one (v3),
# so it installs as an update over copies signed with the old test key.
set -euo pipefail
K="${1:-$HOME/fgradio-keys}"
here="$(cd "$(dirname "$0")/.." && pwd)"
prop() { grep "^$1=" "$K/keystore.properties" | cut -d= -f2-; }
B="$(ls -d "${ANDROID_HOME:-/opt/android-sdk}"/build-tools/* | sort -V | tail -1)"
"${GRADLEW:-$here/gradlew}" -p "$here" :app:assembleRelease --no-daemon -q
in="$here/app/build/outputs/apk/release/app-release-unsigned.apk"
ver="$(grep versionName "$here/app/build.gradle.kts" | sed 's/.*"\(.*\)".*/\1/')"
out="$here/FGRadio-$ver.apk"
"$B/zipalign" -f -p 4 "$in" "$out.tmp"
"$B/apksigner" sign --v1-signing-enabled false \
  --ks "$K/$(prop oldStoreFile)" --ks-pass "pass:$(prop oldStorePassword)" --ks-key-alias "$(prop oldKeyAlias)" \
  --next-signer --ks "$K/$(prop storeFile)" --ks-pass "pass:$(prop storePassword)" --ks-key-alias "$(prop keyAlias)" \
  --lineage "$K/$(prop lineage)" --rotation-min-sdk-version 28 --out "$out" "$out.tmp"
rm -f "$out.tmp" "$out.idsig"
"$B/apksigner" verify --print-certs "$out" | grep -E "DN|SHA-256" || true
echo "signed: $out"
