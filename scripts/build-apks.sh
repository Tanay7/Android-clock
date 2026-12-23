#!/usr/bin/env bash
# Builds GPS Clock without Android Studio or the Android SDK (same approach as Budget Tracker).
#
# Downloads (once, checksum-verified) Google's bundletool (which ships aapt2), the d8 dexer and an
# Android 17 (API 37) framework jar, then produces:
#   build/manual/app.aab         Android App Bundle
#   build/manual/GpsClock.apks   APK set (install with SAI or `bundletool install-apks`)
#   build/manual/GpsClock.apk    universal APK (tap to install)
#
# The app is built for Android 16 and 17: minSdk 36, targetSdk 37.
#
# Signing: uses $KEYSTORE (default ~/.gps-clock/release.jks) with $KEYSTORE_PASS.
# If the keystore does not exist it is created and the password is printed once —
# keep both: updates only install over an app signed with the same key.
#
#   scripts/build-apks.sh --check   compile only (resources + Java), no dex or APKs
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLS="${TOOLS_DIR:-$ROOT/.tools}"
OUT="$ROOT/build/manual"
SRC="$ROOT/app/src/main"

APP_ID=io.github.tanay7.clock
MIN_SDK=36
TARGET_SDK=37
VERSION_CODE=4
VERSION_NAME=2.1.1

KEYSTORE="${KEYSTORE:-$HOME/.gps-clock/release.jks}"
KEY_ALIAS="${KEY_ALIAS:-clock}"

BUNDLETOOL_URL=https://github.com/google/bundletool/releases/download/1.17.2/bundletool-all-1.17.2.jar
BUNDLETOOL_SHA=2d4ad908faea64047c1cc9cb747e6aa667c6ab192e09607bd16b67246a8cd6ae
D8_URL=https://storage.googleapis.com/r8-releases/raw/8.13.25/r8lib.jar
D8_SHA=0d4f2f68c4fcbc9434eff122f41feb6fb1d98efd2faa530cec1abacab1cea03d
MAVEN=https://maven-central.storage-download.googleapis.com/maven2/org/robolectric/android-all
# Android 17 (API 37) classes to compile against…
ANDROID_JAR_URL=$MAVEN/17-robolectric-16653203/android-all-17-robolectric-16653203.jar
ANDROID_JAR_SHA=60f983b8bf180fa0790596c22a130c79ecf18b6d991b719de23100d4d6ff61a1
# …and Android 13 framework resources to link against (bundletool's aapt2 cannot read newer
# resource tables; the app uses no framework resources added after Android 13).
RES_JAR_URL=$MAVEN/13-robolectric-9030017/android-all-13-robolectric-9030017.jar
RES_JAR_SHA=6e67dca81d30295e31ee6a28cfb601b6b66aaeaee51a92386ed099a64cea5996

fetch() {
  local url=$1 file=$2 sha=$3
  if [ ! -f "$file" ]; then
    echo "Downloading $(basename "$file")…"
    curl -fL --retry 3 -o "$file.part" "$url"
    mv "$file.part" "$file"
  fi
  if ! echo "$sha  $file" | sha256sum -c --status -; then
    echo "Checksum mismatch for $file" >&2
    exit 1
  fi
}

mkdir -p "$TOOLS"
fetch "$BUNDLETOOL_URL" "$TOOLS/bundletool.jar" "$BUNDLETOOL_SHA"
fetch "$D8_URL" "$TOOLS/r8lib.jar" "$D8_SHA"
fetch "$ANDROID_JAR_URL" "$TOOLS/android.jar" "$ANDROID_JAR_SHA"
fetch "$RES_JAR_URL" "$TOOLS/android-res.jar" "$RES_JAR_SHA"
BUNDLETOOL=(java -jar "$TOOLS/bundletool.jar")
ANDROID_JAR="$TOOLS/android.jar"
AAPT2="$TOOLS/aapt2"
if [ ! -x "$AAPT2" ]; then
  unzip -p "$TOOLS/bundletool.jar" linux/aapt2 > "$AAPT2"
  chmod +x "$AAPT2"
fi
JDK_HOME="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"

rm -rf "$OUT"
mkdir -p "$OUT"/{gen,classes,dex,module}

echo "Compiling resources…"
sed "s|<manifest |<manifest package=\"$APP_ID\" |" "$SRC/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"
"$AAPT2" compile --dir "$SRC/res" -o "$OUT/res.zip"
"$AAPT2" link --proto-format -o "$OUT/linked.apk" -I "$TOOLS/android-res.jar" \
  --manifest "$OUT/AndroidManifest.xml" \
  --min-sdk-version "$MIN_SDK" --target-sdk-version "$TARGET_SDK" \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  -A "$SRC/assets" --java "$OUT/gen" "$OUT/res.zip"
# the same resources in binary form, for the Robolectric tests (scripts/test.sh)
"$AAPT2" link -o "$OUT/resources.ap_" -I "$TOOLS/android-res.jar" \
  --manifest "$OUT/AndroidManifest.xml" \
  --min-sdk-version "$MIN_SDK" --target-sdk-version "$TARGET_SDK" \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  -A "$SRC/assets" "$OUT/res.zip"

echo "Compiling Java…"
LOG="$OUT/javac.log"
if ! javac --release 17 -proc:none -nowarn -encoding UTF-8 -Xmaxerrs 500 -cp "$ANDROID_JAR" -d "$OUT/classes" \
  $(find "$SRC/java" "$OUT/gen" -name '*.java') > "$LOG" 2>&1; then
  grep -v -e 'JAVA_TOOL_OPTIONS' -e '_JAVA_OPTIONS' "$LOG" >&2
  echo "javac failed" >&2
  exit 1
fi
[ "${1:-}" = "--check" ] && { echo "Compiled."; exit 0; }

echo "Dexing…"
java -cp "$TOOLS/r8lib.jar" com.android.tools.r8.D8 --release --min-api "$MIN_SDK" \
  --lib "$ANDROID_JAR" --lib "$JDK_HOME" --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

echo "Building app bundle…"
(
  cd "$OUT/module"
  unzip -q ../linked.apk
  mkdir -p manifest dex
  mv AndroidManifest.xml manifest/
  cp ../dex/*.dex dex/
  zip -qr ../base.zip .
)
"${BUNDLETOOL[@]}" build-bundle --modules="$OUT/base.zip" --output="$OUT/app.aab"

if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  KEYSTORE_PASS="${KEYSTORE_PASS:-$(head -c 18 /dev/urandom | base64 | tr -d '/+=')}"
  keytool -genkeypair -keystore "$KEYSTORE" -storetype PKCS12 -alias "$KEY_ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=GPS Clock" \
    -storepass "$KEYSTORE_PASS" -keypass "$KEYSTORE_PASS" >/dev/null 2>&1
  echo "Created signing key $KEYSTORE (password: $KEYSTORE_PASS) — keep both safe."
fi
: "${KEYSTORE_PASS:?Set KEYSTORE_PASS to the password of $KEYSTORE}"
SIGN=(--ks="$KEYSTORE" --ks-key-alias="$KEY_ALIAS" --ks-pass="pass:$KEYSTORE_PASS" --key-pass="pass:$KEYSTORE_PASS")

echo "Building APK set…"
"${BUNDLETOOL[@]}" build-apks --bundle="$OUT/app.aab" --output="$OUT/GpsClock.apks" "${SIGN[@]}"
"${BUNDLETOOL[@]}" build-apks --bundle="$OUT/app.aab" --output="$OUT/universal.apks" --mode=universal "${SIGN[@]}"
unzip -p "$OUT/universal.apks" universal.apk > "$OUT/GpsClock.apk"
rm "$OUT/universal.apks"

echo "Done:"
ls -l "$OUT/app.aab" "$OUT/GpsClock.apks" "$OUT/GpsClock.apk"
