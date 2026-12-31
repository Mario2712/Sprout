# Dropbox einrichten

Einmalig, am besten am PC, mit dem Dropbox-Konto, in dem die Daten liegen sollen. Dauert etwa 10 Minuten.
Einzelne Bezeichnungen können bei Dropbox leicht abweichen.

## 1. Zwei Dropbox-Apps anlegen

Eine für „Sprout Debug“ zum Testen und eine für „Sprout“. Für jede:

1. <https://www.dropbox.com/developers/apps> öffnen → **Create app**
2. **Scoped access** wählen
3. **App folder** wählen, **nicht** „Full Dropbox“. Das lässt sich später nicht mehr ändern.
4. Namen vergeben. Er muss weltweit einmalig sein und wird zum Ordnernamen, z. B. `Sprout-Debug-` oder `Sprout-`
   plus ein paar zufällige Zeichen. → **Create app**
5. Reiter **Permissions**: `files.metadata.read`, `files.metadata.write`, `files.content.read` und
   `files.content.write` einschalten → unten **Submit**. Unbedingt vor der ersten Anmeldung in der App.
6. Reiter **Settings**: **App key** kopieren. Das **App secret** wird nicht gebraucht: nirgends eintragen, nicht weitergeben.

## 2. Keys in GitHub eintragen

Im Repository: **Settings** → **Secrets and variables** → **Actions** → Reiter **Variables**.
Vorhandene Werte über den Stift ersetzen.

| Name | Inhalt |
|---|---|
| `DROPBOX_APP_KEY_DEBUG` | App key der Debug-App |
| `DROPBOX_APP_KEY_RELEASE` | App key der anderen App |

Danach muss die App neu gebaut werden, erst dann kennt sie die neuen Keys.

## 3. Handys verbinden

Beide Handys benutzen **dasselbe** Dropbox-Konto.

1. **Erstes Handy:** Zahnrad → „Gemeinsam nutzen (Dropbox)“ → **Bei Dropbox anmelden**, Zugriff erlauben, den Code
   in die App einfügen → **Verbinden**. Einmal „Jetzt synchronisieren“ antippen.
2. **Zweites Handy, ohne Passwort:** **Link an ein anderes Gerät schicken** antippen und den Link dorthin senden, wo das
   Dropbox-Konto angemeldet ist. Dort öffnen, Zugriff erlauben, den Code zurückschicken und am zweiten Handy einfügen.
   Der Link und der Code sind nur zusammen mit dem zweiten Handy brauchbar.

Die Dateien liegen danach in der Dropbox unter `Apps/<Name der Dropbox-App>/Debug` bzw. `…/Release`.
Dort nichts umbenennen, verschieben oder bearbeiten.

## Von einer früheren Version umsteigen (bis 0.29.0)

Die Einträge sind auf den Handys gespeichert und wandern beim ersten Synchronisieren von selbst mit.
Nur Fotos und PDFs müssen einmal umziehen:

1. Vor dem Update auf beiden Handys synchronisieren.
2. Update installieren und beide Handys neu verbinden (Schritt 3).
3. In der Dropbox die Ordner `Fotos`, `Dokumente` und `Vorschau` aus dem alten `Debug`-Ordner in den neuen kopieren.
   Gibt es sie nicht, ist nichts zu tun.
4. Wenn alles stimmt: die alten Dropbox-Apps auf der Entwicklerseite löschen. Damit ist auch der alte Zugang ungültig.

## Handy verloren

Auf <https://www.dropbox.com/account/connected_apps> Sprout trennen. Danach müssen sich beide Handys neu anmelden.

## Hinweise

Der App key ist nicht geheim: Er steckt in jeder APK und gibt allein keinen Zugriff auf Dateien.
Die App bleibt im Status „Development“, eine Freigabe durch Dropbox ist nicht nötig.
