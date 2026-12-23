#!/usr/bin/env bash
# Runs the unit and Robolectric tests without Android Studio or the Android SDK:
#   scripts/test.sh                 all tests
#   scripts/test.sh CoreTest        one class (simple name)
#   SCREENSHOTS=build/screenshots scripts/test.sh ScreensTest   Android 17 only, also saves screenshots
# Compiles the app with scripts/build-apks.sh --check, fetches JUnit and Robolectric with Maven
# (from Maven Central) once, then runs JUnit. The app tests run on Android 16 and 17 with Robolectric.
# Each class and Android version is a process of its own, $JOBS at a time (default: one per 4 GB of
# memory, at most one per processor); their output is in build/test/out.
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
mkdir -p "$TEST/classes" "$TEST/stubs" "$TEST/out"
compile() { # output folder, class path, source folder
  if ! javac --release 17 -proc:none -nowarn -encoding UTF-8 -cp "$2" -d "$1" $(find "$3" -name '*.java') > "$TEST/out/javac.log" 2>&1; then
    grep -v -e JAVA_TOOL_OPTIONS -e _JAVA_OPTIONS "$TEST/out/javac.log" >&2
    echo "Test compilation failed" >&2
    exit 1
  fi
}
# androidx.test:monitor is only on Google's Maven: a few stand-in classes for what Robolectric calls
compile "$TEST/stubs" "$ROOT/.tools/android.jar" scripts/test-stubs
export CP="$TEST/classes:$TEST/config:$OUT/classes:$TEST/stubs:$LIBS/*:$ROOT/.tools/android.jar"
compile "$TEST/classes" "$CP" app/src/test/java
cp -r app/src/test/resources/. "$TEST/classes/"

# the longest first, so that they do not run alone at the end
NAMES=("$@")
[ $# -gt 0 ] || NAMES=(MonkeyTest CombinationsTest $(find app/src/test/java -name '*Test.java' -printf '%s %f\n' | sort -rn \
  | sed 's/.* //; s/\.java$//' | grep -v -e '^MonkeyTest$' -e '^CombinationsTest$'))
RUNS=()
for name in "${NAMES[@]}"; do
  file=$(find app/src/test/java -name "$name.java")
  [ -n "$file" ] || { echo "No test class $name" >&2; exit 1; }
  class=$(echo "${file#app/src/test/java/}" | sed 's|/|.|g; s|\.java$||')
  if ! grep -q RobolectricTestRunner "$file"; then RUNS+=("$class -")
  elif [ -n "${SCREENSHOTS:-}" ]; then RUNS+=("$class 37") # one version, as both would write the same files
  else RUNS+=("$class 36" "$class 37"); fi
done

if [ -z "${JOBS:-}" ]; then
  JOBS=$(( $(awk '/MemTotal/ {print $2}' /proc/meminfo) / 4000000 ))
  [ "$JOBS" -le "$(nproc)" ] || JOBS=$(nproc)
  [ "$JOBS" -ge 1 ] || JOBS=1
fi
one() {
  local log="$LOGS/$1.$2.txt" sdk=()
  [ "$2" = - ] || sdk=(-Drobolectric.enabledSdks="$2")
  if java -Xmx2500m -Djava.awt.headless=true -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Drobolectric.logging.enabled=false \
      "${sdk[@]}" -cp "$CP" org.junit.runner.JUnitCore "$1" > "$log" 2>&1 && grep -q '^OK (' "$log"; then
    echo "ok      $1 $2  $(grep '^OK (' "$log")"
  else
    echo "FAILED  $1 $2  (see $log)"
    grep -m5 -A3 '^[0-9]*) ' "$log" || tail -5 "$log"
    return 1
  fi
}
export -f one
export LOGS="$TEST/out"
echo "Running ${#RUNS[@]} test runs, $JOBS at a time…"
printf '%s\n' "${RUNS[@]}" | xargs -P "$JOBS" -L1 bash -c 'one "$0" "$1"' || { echo "SOME TESTS FAILED" >&2; exit 1; }
echo "All tests passed."
