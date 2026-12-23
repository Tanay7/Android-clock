#!/usr/bin/env bash
# Runs the unit and Robolectric tests without Android Studio or the Android SDK:
#   scripts/test.sh                 all tests
#   scripts/test.sh CoreTest        one class (simple name)
#   SCREENSHOTS=build/screenshots scripts/test.sh ScreensTest   also saves screenshots
# Compiles the app with scripts/build-apks.sh --check, fetches JUnit and Robolectric with Maven
# (from Maven Central) once, then runs JUnit. Robolectric runs the tests on Android 16 and 17 (see
# app/src/test/resources/robolectric.properties).
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$PWD"
OUT="$ROOT/build/manual"
TEST="$ROOT/build/test"
LIBS="$TEST/libs"

bash scripts/build-apks.sh --check

if [ ! -f "$LIBS/.done" ]; then
  echo "Fetching test libraries…"
  rm -rf "$LIBS"
  mvn -q -B -f scripts/test-deps.xml dependency:copy-dependencies -DoutputDirectory="$LIBS" -DincludeScope=runtime
  touch "$LIBS/.done"
fi

# where Robolectric finds the app's manifest, resources and assets (as the Android Gradle plugin would say)
mkdir -p "$TEST/config/com/android/tools"
cat > "$TEST/config/com/android/tools/test_config.properties" <<PROPS
android_resource_apk=$OUT/resources.ap_
android_merged_manifest=$OUT/AndroidManifest.xml
android_merged_assets=$ROOT/app/src/main/assets
android_custom_package=io.github.tanay7.clock
PROPS

echo "Compiling tests…"
rm -rf "$TEST/classes" "$TEST/stubs"
mkdir -p "$TEST/classes" "$TEST/stubs"
# androidx.test:monitor is only on Google's Maven: a few stand-in classes for what Robolectric calls
javac --release 17 -proc:none -nowarn -encoding UTF-8 -cp "$ROOT/.tools/android.jar" -d "$TEST/stubs" \
  $(find scripts/test-stubs -name '*.java') 2>&1 | grep -v -e JAVA_TOOL_OPTIONS -e _JAVA_OPTIONS || true
CP="$OUT/classes:$TEST/stubs:$LIBS/*"
javac --release 17 -proc:none -nowarn -encoding UTF-8 -cp "$CP:$ROOT/.tools/android.jar" -d "$TEST/classes" \
  $(find app/src/test/java -name '*.java') 2>&1 | grep -v -e JAVA_TOOL_OPTIONS -e _JAVA_OPTIONS || true
[ -n "$(find "$TEST/classes" -name '*.class' -print -quit)" ] || { echo "Test compilation failed" >&2; exit 1; }
cp -r app/src/test/resources/. "$TEST/classes/"

if [ $# -gt 0 ]; then
  CLASSES=()
  for name in "$@"; do
    CLASSES+=("$(cd "$TEST/classes" && find . -name "$name.class" | sed 's|^\./||; s|\.class$||; s|/|.|g')")
  done
else
  CLASSES=($(cd "$TEST/classes" && find . -name '*Test.class' | sed 's|^\./||; s|\.class$||; s|/|.|g' | sort))
fi

echo "Running ${#CLASSES[@]} test classes…"
java -Xmx4g -Djava.awt.headless=true \
  -Drobolectric.logging.enabled=false \
  -cp "$TEST/classes:$TEST/config:$CP:$ROOT/.tools/android.jar" org.junit.runner.JUnitCore "${CLASSES[@]}"
