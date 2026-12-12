#!/usr/bin/env bash
# Compares the armeabi-v7a release APK with the published 1.3.0 one.
# Both are signed here with the same throwaway key made for this job only
# (never published, never uploaded), so the signature costs the same on both
# and only the contents count. Fails when the new APK is not smaller.
#
# usage: apk_size.sh <new unsigned armeabi-v7a apk>
set -euo pipefail
NEW_UNSIGNED=$1
BASE_URL=https://github.com/hadidevelop/nava-music/releases/download/v1.3.0/NavaMusic-1.3.0-armeabi-v7a-release.apk
BASE_PUBLISHED=2992265
work=$(mktemp -d)
BT=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)

curl -fsSL -o "$work/old.apk" "$BASE_URL"
old_published=$(stat -c %s "$work/old.apk")
if [ "$old_published" != "$BASE_PUBLISHED" ]; then
  echo "::error::1.3.0 APK is $old_published bytes, expected $BASE_PUBLISHED"; exit 1
fi

pass=$(head -c 24 /dev/urandom | base64)
keytool -genkeypair -keystore "$work/k.jks" -storepass "$pass" -keypass "$pass" -alias k \
  -keyalg RSA -keysize 2048 -validity 1 -dname "CN=size check" > /dev/null 2>&1

sign() {
  "$BT/zipalign" -p -f 4 "$1" "$2.aligned"
  "$BT/apksigner" sign --ks "$work/k.jks" --ks-pass "pass:$pass" --ks-key-alias k --min-sdk-version 24 --out "$2" "$2.aligned"
  rm -f "$2.aligned" "$2.idsig"
}
# 1.3.0 without its own signature, then both signed the same way.
cp "$work/old.apk" "$work/old-unsigned.apk"
zip -q -d "$work/old-unsigned.apk" 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/*.EC' 'META-INF/MANIFEST.MF' || true
sign "$work/old-unsigned.apk" "$work/old-signed.apk"
sign "$NEW_UNSIGNED" "$work/new-signed.apk"

old=$(stat -c %s "$work/old-signed.apk")
new=$(stat -c %s "$work/new-signed.apk")
raw=$(stat -c %s "$NEW_UNSIGNED")
echo "1.3.0 published (release key):        $old_published bytes"
echo "1.3.0 re-signed with the check key:    $old bytes"
echo "new unsigned:                          $raw bytes"
echo "new signed with the check key:         $new bytes"
echo "difference:                            $((new - old)) bytes ($(( (new - old) * 1000 / old )) per mille)"
{
  echo "### armeabi-v7a APK size"
  echo "| | bytes |"
  echo "|---|---|"
  echo "| 1.3.0 published | $old_published |"
  echo "| 1.3.0, same check key | $old |"
  echo "| this build, same check key | $new |"
  echo "| difference | $((new - old)) |"
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
unzip -lv "$NEW_UNSIGNED" | sort -k3 -n -r | head -12 || true
rm -rf "$work"
if [ "$new" -ge "$old" ]; then
  echo "::error::armeabi-v7a APK did not get smaller than 1.3.0 ($new >= $old)"; exit 1
fi
