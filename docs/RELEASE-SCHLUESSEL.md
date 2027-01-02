# Release-Schlüssel erstellen

Mit diesem Schlüssel wird die Release-APK signiert. Du machst das **einmal**, am PC **oder** am
Smartphone.

- Schlüssel und Passwort nie ins Repository, in einen Chat oder in ein Issue stellen.
- Beides sichern. Ohne sie lassen sich installierte Release-Apps nicht mehr aktualisieren;
  GitHub zeigt gespeicherte Secrets nicht mehr an.

## 1. Passwort erzeugen

Erzeuge im Passwortmanager ein neues Passwort: mindestens 20 Zeichen, nur Buchstaben und Ziffern.

## 2a. Schlüssel am PC erstellen

**Java installieren**

- Windows (PowerShell): `winget install EclipseAdoptium.Temurin.21.JDK`, danach PowerShell neu öffnen
- macOS mit Homebrew: `brew install --cask temurin@21`
- Ubuntu/Debian: `sudo apt install openjdk-21-jdk-headless`

**Schlüssel erzeugen** (eine Zeile, auf allen Systemen gleich; das Passwort wird abgefragt):

```
keytool -genkeypair -keystore sprout-release.p12 -storetype PKCS12 -alias sprout -keyalg RSA -keysize 4096 -validity 18250 -dname "CN=Sprout"
```

Die Datei liegt danach im aktuellen Ordner. `CN=Sprout` ist Absicht: Diese Angabe steht öffentlich
in jeder APK.

**Als Text in die Zwischenablage kopieren**

- Windows (PowerShell): `[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\sprout-release.p12")) | Set-Clipboard`
- macOS: `base64 -i sprout-release.p12 | tr -d '\n' | pbcopy`
- Linux: `base64 -w0 sprout-release.p12`, dann die Ausgabe kopieren

Weiter mit Schritt 3.

## 2b. Schlüssel am Smartphone erstellen

1. [Termux](https://github.com/termux/termux-app/releases) installieren (Version von GitHub oder F-Droid).
2. In Termux nacheinander eingeben:

   ```
   pkg update
   pkg install openjdk-21
   termux-setup-storage
   ```

   Den Speicherzugriff erlauben.
3. Den `keytool`-Befehl aus 2a eingeben.
4. Für die Sicherung in die Downloads kopieren: `cp sprout-release.p12 ~/storage/downloads/`
5. Den Text ausgeben: `base64 -w0 sprout-release.p12`. Ausgabe lange antippen, vollständig
   markieren und kopieren.

## 3. In GitHub hinterlegen

Am Smartphone im Browser, nicht in der GitHub-App; bei Bedarf „Desktopwebsite“ einschalten.

1. Repository → **Settings** → **Environments** → **New environment**, Name: `release`
2. **Required reviewers** einschalten und dich selbst eintragen. So startet kein Release ohne dich.
3. Bei **Deployment branches and tags** „Selected branches and tags“ wählen und eine **Tag**-Regel `v*`
   anlegen.
4. Unter **Environment secrets** zwei Einträge anlegen:

   | Name | Inhalt |
   |---|---|
   | `RELEASE_KEYSTORE_BASE64` | der kopierte lange Text |
   | `RELEASE_KEYSTORE_PASSWORD` | das Passwort |

## 4. Sichern und aufräumen

1. `sprout-release.p12` als Anhang im Passwortmanager speichern, dazu eine zweite Kopie, z. B. auf
   einem USB-Stick.
2. Sicherung prüfen: `keytool -list -keystore sprout-release.p12` muss nach dem Passwort den
   Eintrag `sprout` zeigen.
3. Erst dann die Datei aus Arbeitsordner, Downloads und Papierkorb löschen und die Zwischenablage
   leeren.

## 5. Neue Version veröffentlichen

1. **Releases** → **Draft a new release**, neuen Tag wie `v1.2.0` eintragen, als Target den getesteten Branch wählen
   → **Publish release**. Der letzte Commit darf kein `[skip ci]` im Text haben, sonst startet nichts.
2. **Actions** → **Release** → **Review deployments** → freigeben.
3. Nach einigen Minuten hängt die signierte APK am Release, und die App meldet das Update.
