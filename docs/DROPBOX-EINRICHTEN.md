# Dropbox-App anlegen

Einmalig, im Browser, mit dem Dropbox-Konto, in dem die Daten liegen sollen. Einzelne Bezeichnungen
können bei Dropbox leicht abweichen.

1. <https://www.dropbox.com/developers/apps> öffnen → **Create app**
2. **Scoped access** wählen, dann **App folder** (nicht „Full Dropbox“).
3. Einen eindeutigen Namen vergeben, z. B. `Sprout-` plus ein paar zufällige Zeichen.
4. Unter **Permissions** einschalten und speichern: `files.metadata.read`, `files.metadata.write`,
   `files.content.read`, `files.content.write`
5. Unter **Settings** den **App key** kopieren. Das **App secret** wird nicht gebraucht: nirgends
   eintragen und nicht weitergeben.
6. Schritte 1–5 für die Debug-App wiederholen, z. B. `Sprout-Debug-…`.
7. In GitHub: **Settings** → **Secrets and variables** → **Actions** → Reiter **Variables**:

   | Name | Inhalt |
   |---|---|
   | `DROPBOX_APP_KEY_RELEASE` | App key der ersten App |
   | `DROPBOX_APP_KEY_DEBUG` | App key der Debug-App |

## Eigenen Speicherort wählen

Dropbox legt den Ordner der App beim ersten Verbinden unter `Apps/<Name der App>` an. Du kannst ihn
danach auf dropbox.com in einen anderen Ordner verschieben, z. B. nach `Persönlich/Baby`. Die App
arbeitet weiter mit ihm und sieht nach wie vor nur diesen einen Ordner.

- Den ganzen App-Ordner verschieben, nicht nur die Dateien darin.
- Weder der App-Ordner noch ein Ordner darüber darf in Dropbox freigegeben sein.
- Die App sieht keine Dateien, die neben dem App-Ordner liegen.
- Die Datei `sprout.json` nicht umbenennen, verschieben oder bearbeiten.

## Hinweise

Der App key ist nicht geheim: Er steckt in jeder APK und gibt allein keinen Zugriff auf Dateien.
Die App bleibt im Status „Development“, eine Freigabe durch Dropbox ist nicht nötig.
