# Dropbox-App anlegen

Einmalig, im Browser, mit dem Dropbox-Konto, in dem der Baby-Ordner liegt. Einzelne Bezeichnungen
können bei Dropbox leicht abweichen.

1. <https://www.dropbox.com/developers/apps> öffnen → **Create app**
2. **Scoped access** wählen, dann **Full Dropbox**. Mit „App folder“ sind freigegebene Ordner nicht möglich.
3. Einen eindeutigen Namen vergeben, z. B. `Sprout-` plus ein paar zufällige Zeichen.
4. Unter **Permissions** einschalten und speichern: `files.metadata.read`, `files.metadata.write`,
   `files.content.read`, `files.content.write`
5. Unter **Settings** den **App key** kopieren. Das **App secret** wird nicht gebraucht: nirgends
   eintragen und nicht weitergeben.
6. Schritte 1–5 für die Debug-App wiederholen, z. B. `Sprout-Debug-…`.
7. Bei beiden Apps unter **Settings** weitere Nutzer erlauben (**Enable additional users**), damit sich
   auch das zweite Dropbox-Konto anmelden kann.
8. In GitHub: **Settings** → **Secrets and variables** → **Actions** → Reiter **Variables**:

   | Name | Inhalt |
   |---|---|
   | `DROPBOX_APP_KEY_RELEASE` | App key der ersten App |
   | `DROPBOX_APP_KEY_DEBUG` | App key der Debug-App |

## Ordner teilen und Handys verbinden

1. Den gemeinsamen Ordner in Dropbox anlegen, z. B. `Familie/Baby`, und mit **„Kann bearbeiten“** für das
   zweite Konto freigeben. Dort die Einladung annehmen und den Ordner zur Dropbox hinzufügen.
2. **Erstes Handy:** Geburtstermin eingeben, dann in den Einstellungen (Zahnrad) den Ordner eintragen, z. B. `Familie/Baby`,
   und bei Dropbox anmelden.
3. **Zweites Handy:** In der Einrichtung den Namen eingeben und unter „Mit vorhandenen Daten verbinden“
   den Ordner eintragen, wie er im **eigenen** Konto heißt, meist nur `Baby`. Dann mit dem eigenen
   Dropbox-Konto anmelden.

Darin legt die App selbst einen Unterordner an: `Debug` für „Sprout Debug“, `Release` für „Sprout“.
In der App nur den gemeinsamen Ordner eintragen, nicht den Unterordner.
Die Unterordner und ihre Dateien nicht umbenennen, verschieben oder bearbeiten.

**Handy verloren:** Auf dropbox.com im betroffenen Konto unter den verbundenen Apps Sprout trennen.

## Hinweise

Der App key ist nicht geheim: Er steckt in jeder APK und gibt allein keinen Zugriff auf Dateien.
Die App bleibt im Status „Development“, eine Freigabe durch Dropbox ist nicht nötig.
