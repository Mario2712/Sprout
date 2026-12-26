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

## Speicherort wählen

**Mit „App folder“ (empfohlen):** Dropbox legt beim ersten Verbinden `Apps/<Name der App>` an. Du kannst
diesen Ordner danach auf dropbox.com verschieben, z. B. in `Familie/Baby`. Das Feld „Ordner in der
Dropbox“ bleibt in der App leer. Weder der App-Ordner noch ein Ordner darüber darf freigegeben sein.

**Mit „Full Dropbox“:** Den Ordner in Dropbox anlegen und in der App unter „Mehr“ → „Ordner in der
Dropbox“ eintragen, z. B. `Familie/Baby`. Die App benutzt nur diesen Ordner. Der gespeicherte Zugang
auf beiden Handys und im QR-Code gilt aber für die **gesamte** Dropbox.

Der Zugriffstyp einer Dropbox-App lässt sich nicht nachträglich ändern. Zum Wechseln eine neue
Dropbox-App anlegen, den neuen App key in GitHub eintragen und die alte App löschen.

Die Dateien `sprout.json` und `sprout-debug.json` nicht umbenennen, verschieben oder bearbeiten.

## Hinweise

Der App key ist nicht geheim: Er steckt in jeder APK und gibt allein keinen Zugriff auf Dateien.
Die App bleibt im Status „Development“, eine Freigabe durch Dropbox ist nicht nötig.
