#!/usr/bin/env bash
# Prüft App-ID, Version und Signatur einer APK.
# Aufruf: check-apk.sh <apk> <App-ID> <versionCode> <versionName> <debug|release>
set -euo pipefail
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
INFO=$("$BT/aapt2" dump badging "$1" | head -1); echo "$INFO"
grep -q "name='$2' versionCode='$3' versionName='$4'" <<<"$INFO" || { echo "App-ID oder Version falsch"; exit 1; }
! "$BT/aapt2" dump permissions "$1" | grep -E "CAMERA|LOCATION|CONTACTS" || { echo "Unerwartete Berechtigung"; exit 1; }
CERT=$("$BT/apksigner" verify --print-certs "$1"); echo "$CERT"
if [ "$5" = debug ]; then grep -q 'CN=Sprout Debug' <<<"$CERT"
else grep -qE 'CN=Sprout$' <<<"$CERT"; fi || { echo "Falscher Signaturschlüssel"; exit 1; }
