#!/usr/bin/env python3
"""Bedient die verkleinerte Release-App von außen, weil sie keine Testschnittstelle hat.

Findet Fehler, die nur durch das Verkleinern entstehen, und misst den Start gegenüber der Debug-App.
Aufruf: release-probe.py <release.apk> <App-ID der Debug-App> <Ausgabeordner>
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

APK, DEBUG_APP, OUT = sys.argv[1:4]
APP = "at.sprout.app"
ACTIVITY = "at.sprout.app.MainActivity"


def adb(*args, check=True):
    return subprocess.run(["adb", *args], check=check, capture_output=True, text=True, timeout=120).stdout


def nodes():
    for _ in range(5):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
        text = adb("shell", "cat", "/sdcard/ui.xml", check=False)
        if text.strip().startswith("<?xml"):
            return list(ET.fromstring(text).iter("node"))
        time.sleep(1)
    raise SystemExit("Oberfläche nicht lesbar")


def label(n):
    return (n.get("text") or "", n.get("content-desc") or "")


def find(what, exact=True):
    for n in nodes():
        # Zusammengefasste Knöpfe melden ihre Texte mit Komma getrennt.
        if any(what in [t, *re.split(r", |\n", t)] if exact else what in t for t in label(n)):
            return n
    return None


def expect(what, exact=False, seconds=15):
    end = time.time() + seconds
    while time.time() < end:
        n = find(what, exact)
        if n is not None:
            return n
        time.sleep(0.5)
    fail(f"„{what}“ nicht gefunden. Zu sehen: {[t for n in nodes() for t in label(n) if t]}")


def tab(what):
    """Die Leiste steht ganz unten; „Heute“ und „Plan“ kommen auch darüber vor."""
    found = [n for n in nodes() if what in label(n)] or [expect(what, True)]
    press(max(found, key=lambda n: bounds(n)[1]))


def bounds(n):
    return tuple(map(int, re.findall(r"\d+", n.get("bounds"))))


def press(n):
    x1, y1, x2, y2 = bounds(n)
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(1)


def tap(what, exact=True, scroll=False):
    for _ in range(6 if scroll else 1):
        n = find(what, exact)
        if n is not None:
            break
        adb("shell", "input", "swipe", "500", "1600", "500", "900", "300")
        time.sleep(1)
    n = n if n is not None else expect(what, exact)
    press(n)


def hide_keyboard():
    time.sleep(1)
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
        adb("shell", "input", "keyevent", "BACK")
        time.sleep(1)


def fail(message):
    print(f"FEHLGESCHLAGEN: {message}")
    print(adb("logcat", "-d", "-s", "AndroidRuntime:E", check=False)[-4000:])
    with open(f"{OUT}/release-probe.png", "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    raise SystemExit(1)


def start(app):
    adb("shell", "am", "force-stop", app)
    time.sleep(1)
    out = adb("shell", "am", "start", "-W", "-n", f"{app}/{ACTIVITY}")
    return int(re.search(r"TotalTime: (\d+)", out).group(1))


print("== ReleaseProbe")
adb("install", APK)
adb("shell", "pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")
adb("logcat", "-c")
start(APP)

# Einrichtung
expect("Willkommen bei Sprout")
tap("Dein Name")
adb("shell", "input", "text", "Test")
hide_keyboard()
tap("Geburtstermin wählen", scroll=True)
tap("OK")
tap("Los geht's", scroll=True)
expect("SSW 41")
tap("Einstellungen")
expect("Bei Dropbox anmelden")
tap("Zurück")

# Alle Bereiche öffnen
for area, seen in (("Plan", "Zeitstrahl"), ("Listen", "Besorgungen"), ("Akte", "Karenz und Geld")):
    tab(area)
    expect(seen)
tab("Plan")
for view, seen in (("Monat", "Mo"), ("Vorsorge", "Untersuchungen"), ("Zeitstrahl", "Termin")):
    tap(view)
    expect(seen)

# Eintrag anlegen, dabei drehen: Der offene Eintrag muss erhalten bleiben
tab("Heute")
tap("Neuer Eintrag")
tap("Notiz")
expect("Neue Notiz")
adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
adb("shell", "settings", "put", "system", "user_rotation", "1")
time.sleep(3)
adb("shell", "settings", "put", "system", "user_rotation", "0")
time.sleep(3)
expect("Neue Notiz")
tap("Titel", scroll=False)
adb("shell", "input", "text", "Probelauf")
hide_keyboard()
tap("Speichern")

# Beenden und neu starten: Die Daten müssen lesbar sein
start(APP)
tab("Akte")
tap("Notizen und Dokumente", scroll=True)
expect("Probelauf")

time.sleep(5)
log = adb("logcat", "-d")
bad = [l for l in log.splitlines() if re.search(r"FATAL EXCEPTION|Could not (create|instantiate) .*Worker|ClassNotFoundException.*sprout|NoSuchMethodError", l)]
if bad:
    fail("\n".join(bad[:10]))


def median(app):
    adb("shell", "cmd", "package", "compile", "-m", "speed-profile", "-f", app, check=False)
    return sorted(start(app) for _ in range(5))[2]


adb("shell", "pm", "grant", DEBUG_APP, "android.permission.POST_NOTIFICATIONS", check=False)
print(f"OK (Release-Probe). Start im Emulator, Mittel aus 5: Release {median(APP)} ms, Debug {median(DEBUG_APP)} ms")
