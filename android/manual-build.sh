#!/bin/bash
# Manual pipeline for the native English Vocabulary app (Gradle cannot run in
# this sandbox): aapt2 compile+link -> javac -> d8 -> zipalign -> apksigner.
# Version is passed as $1 (code) and $2 (name). Signed with the SAME keystore
# as the old web-wrapper app, same package, so it installs as an update.
set -e
VC=${1:?versionCode}
VN=${2:?versionName}
SDK=/home/hatch/workspace/android-build/android-sdk
BT=$SDK/build-tools/36.1.0
ANDROID_JAR=$SDK/platforms/android-36/android.jar
export JAVA_HOME=/home/hatch/workspace/android-build/jdk
export PATH=$JAVA_HOME/bin:$BT:$PATH
PROJ=/home/hatch/workspace/android-build/vocab-native
KS_DIR=/home/hatch/workspace/android-build/vocab-twa
OUT=$PROJ/manual-build
MAIN=$PROJ/app/src/main

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

# Link-only manifest copy with the package attribute AGP would inject.
sed 's|<manifest xmlns:android="http://schemas.android.com/apk/res/android">|<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="io.github.dipu69_star.twa">|' \
    "$MAIN/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"

echo "== aapt2 compile =="
"$BT/aapt2" compile --dir "$MAIN/res" -o "$OUT/res.zip"

echo "== aapt2 link =="
"$BT/aapt2" link -o "$OUT/unsigned.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$OUT/AndroidManifest.xml" \
    -A "$MAIN/assets" \
    --java "$OUT/gen" \
    --version-code "$VC" --version-name "$VN" \
    --min-sdk-version 24 --target-sdk-version 36 \
    "$OUT/res.zip"

echo "== javac =="
find "$MAIN/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -cp "$ANDROID_JAR" -d "$OUT/classes" @"$OUT/sources.txt"

echo "== d8 =="
"$BT/d8" --lib "$ANDROID_JAR" --output "$OUT/dex" \
    $(find "$OUT/classes" -name '*.class')

echo "== add dex + zipalign =="
( cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex )
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "== apksigner =="
PW=$(cat "$KS_DIR/keystore-password.txt")
"$BT/apksigner" sign \
    --ks "$KS_DIR/android.keystore" \
    --ks-key-alias android \
    --ks-pass "pass:$PW" --key-pass "pass:$PW" \
    --out "$PROJ/EnglishVocabulary.apk" "$OUT/aligned.apk"
unset PW

echo "== verify =="
"$BT/apksigner" verify --print-certs "$PROJ/EnglishVocabulary.apk" | grep -i "SHA-256" || true
"$BT/aapt2" dump badging "$PROJ/EnglishVocabulary.apk" | head -4
ls -l "$PROJ/EnglishVocabulary.apk"
sha256sum "$PROJ/EnglishVocabulary.apk"
