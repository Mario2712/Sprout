#!/usr/bin/env bash
# Startet einen Emulator und testet die Debug-App samt Update über eine alte Version.
# Aufruf: emulator-test.sh <Systemabbild> <alte.apk> <neue.apk> <test.apk> <neuer versionCode> [verkleinerte Release-APK]
set -euo pipefail
IMAGE=$1 OLD=$2 NEW=$3 TESTS=$4 CODE=$5 RELEASE=${6:-}
APP=at.sprout.app.debug
OUT=${OUT:-emulator-out}; mkdir -p "$OUT"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
export ANDROID_AVD_HOME="$HOME/.android/avd"; mkdir -p "$ANDROID_AVD_HOME"

yes | sdkmanager --install emulator platform-tools "$IMAGE" >/dev/null || true
echo no | avdmanager create avd -n sprout -k "$IMAGE" -d pixel_7 --force
emulator -avd sprout -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect >"$OUT/emulator.log" 2>&1 &
trap 'adb logcat -d > "$OUT/logcat.txt" || true; adb emu kill || true' EXIT
timeout 300 adb wait-for-device
timeout 300 bash -c 'until [ "$(adb shell getprop sys.boot_completed | tr -d "\r")" = 1 ]; do sleep 2; done'
for s in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $s 0; done
adb shell input keyevent 82

run() {
  local cls=$1; shift
  echo "== $cls"
  adb shell am instrument -w "$@" -e class "at.sprout.app.$cls" "$APP.test/androidx.test.runner.AndroidJUnitRunner" | tee "$OUT/$cls.txt"
  # am instrument meldet Fehler nicht über den Exit-Code
  grep -qE '^OK \([1-9]' "$OUT/$cls.txt" || { adb exec-out screencap -p > "$OUT/$cls.png" || true; echo "FEHLGESCHLAGEN: $cls"; exit 1; }
}

adb install "$NEW"; adb install "$TESTS"
run UiTest
adb shell pm clear "$APP"
run LoginTest
adb shell pm clear "$APP"
run ImportTest
adb shell pm clear "$APP"
run BackupTest
adb shell pm clear "$APP"
run ScreenshotTest
# Auch ins Protokoll, damit man die Bilder ohne Download der Artefakte ansehen kann
for n in erklaerung start hinweise baby zeitstrahl monat plus formular vorsorge impfungen listen aufgaben kategorie akte karenz notizen hilfe suche einstellungen papierkorb notfall anhang bild dateien; do
  adb exec-out run-as "$APP" cat "files/shot-$n.jpg" > "$OUT/$n.jpg"
  echo "BILD $n $(base64 -w0 "$OUT/$n.jpg")"
done
adb shell pm clear "$APP"
run DeviceTest
# Mehrmals, weil sich verlorene Daten beim Beenden der App nur manchmal zeigen
for _ in 1 2 3; do
  adb uninstall "$APP"; adb install "$OLD"
  run BeforeUpdate
  adb install -r "$NEW"
  run AfterUpdate -e versionCode "$CODE"
done

[ -z "$RELEASE" ] || python3 scripts/release-probe.py "$RELEASE" "$APP" "$OUT"
