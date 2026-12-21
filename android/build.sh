#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
: "${SDK:?Set ANDROID_SDK_ROOT to an Android SDK with platform 35 and build tools 35.0.0}"
BT="${ANDROID_BUILD_TOOLS:-$SDK/build-tools/35.0.0}"
JAR="${ANDROID_PLATFORM_JAR:-$SDK/platforms/android-35/android.jar}"
[[ -f "$JAR" && -x "$BT/aapt2" ]]
if [[ "${BUILD_UNSIGNED:-0}" != "1" ]]; then
    KEY="${IQAMA_KEYSTORE:?Set IQAMA_KEYSTORE to the existing signing keystore}"
    : "${IQAMA_KEYSTORE_PASSWORD_FILE:?Set IQAMA_KEYSTORE_PASSWORD_FILE to a private file containing its password}"
    [[ -f "$KEY" && -f "$IQAMA_KEYSTORE_PASSWORD_FILE" ]]
fi
mkdir -p build/{generated,classes,dex}
"$BT/aapt2" compile --dir res -o build/resources.zip
"$BT/aapt2" link --manifest AndroidManifest.xml -I "$JAR" --custom-package org.iqamareminder.tirana --java build/generated -o build/base.apk build/resources.zip
find src build/generated -name '*.java' -print > build/sources.txt
rm -rf build/classes build/dex
mkdir -p build/classes build/dex
if [[ -n "${ECJ_JAR:-}" ]]; then
    java -jar "$ECJ_JAR" -8 -proc:none -classpath "$JAR" -d build/classes @build/sources.txt
elif command -v javac >/dev/null; then
    javac --release 8 -classpath "$JAR" -d build/classes @build/sources.txt
else
    java com.sun.tools.javac.Main -source 8 -target 8 -classpath "$JAR" -d build/classes @build/sources.txt
fi
rm -f build/classes.jar
(cd build/classes; zip -qr ../classes.jar .)
"$BT/d8" --min-api 26 --lib "$JAR" --output build/dex build/classes.jar
rm -f build/unaligned.apk build/aligned.apk
cp build/base.apk build/unaligned.apk
(cd build/dex; zip -q ../unaligned.apk classes.dex)
"$BT/zipalign" -P 16 -f 4 build/unaligned.apk build/aligned.apk
if [[ "${BUILD_UNSIGNED:-0}" == "1" ]]; then
    echo "Unsigned verification artifact: build/aligned.apk (not installable)"
    exit 0
fi
"$BT/apksigner" sign --ks "$KEY" --ks-key-alias iqama-dev --ks-pass "file:$IQAMA_KEYSTORE_PASSWORD_FILE" \
    --out build/Iqama-Reminder.apk build/aligned.apk
"$BT/apksigner" verify --verbose --print-certs build/Iqama-Reminder.apk
