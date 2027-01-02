# Sprout – Anforderungen

Status: **Entwurf, wartet auf Freigabe**

> Dieses Repository ist öffentlich. Hier stehen keine persönlichen Daten: kein Geburtstermin,
> keine Termine, Befunde, Fotos oder Zugangsdaten. Das gilt auch für Testdaten, Issues und
> Commit-Texte. Den Geburtstermin gibt man beim ersten Start in der App ein.

## 1. Rahmen

- Android-App für zwei Personen, deutschsprachig, Kotlin und Jetpack Compose. Kein iOS.
- Installation per APK, nicht über den Play Store. Zielgeräte: Pixel 7 und Pixel 8 mit Android 17.
- Ein Kind. Alle Inhalte sind für beide sichtbar, mit Anzeige, wer was geändert hat.
- Vollständig offline nutzbar. Keine App-Sperre.

## 2. Schwangerschaft und Eltern-Kind-Pass

- Der errechnete Geburtstermin (ET) ist die Basis. Ändert er sich, rechnen alle Fristen neu.
  Nach der Geburt gilt das Geburtsdatum.
- Zählweise: „10. SSW“ = 9+0 bis 9+6.
- Das Untersuchungsprogramm ist bis zum 5. Geburtstag vorbefüllt, je mit Zeitfenster und
  Kennzeichen „relevant fürs Kinderbetreuungsgeld“ oder „empfohlen“.
- Datenbasis mit Quellen und Prüfdatum: [UNTERSUCHUNGEN.md](UNTERSUCHUNGEN.md).
- Status: offen → vereinbart → durchgeführt → bestätigt → an die Kasse geschickt.
- Optionale Vorlagen: Ersttrimester-Screening/Combined Test, NIPT, Präeklampsie-Screening,
  Organscreening, Zuckertest, B-Streptokokken. Eigene Untersuchungen sind möglich.
- Behörden und Arbeit als Checkliste mit Fristen und offiziellen Links: Mutterschutz, Wochengeld,
  Papamonat, Karenz, Kinderbetreuungsgeld, Familienbeihilfe, Geburtsurkunde, Mitversicherung.

## 3. Inhalte

- **Termine:** Datum, Uhrzeit, Ort, Arzt/Ärztin, Begleitung, Notiz, Fragen, Dateien, Status.
  Arzt/Ärztin und Ort werden aus früheren Terminen und Kontakten vorgeschlagen (`Suggest.kt`).
- **Aufgaben:** nach Dringlichkeit gereiht, mit Datum auch in der Monatsansicht. Umwandelbar in einen Termin.
- **Kategorien:** Auswahlliste mit freier Eingabe bei Terminen, Aufgaben, Besorgungen, Fragen und Kontakten.
- **Besorgungen:** Kategorie, Zuständigkeit, Priorität, Preis, Link, Herkunft, Budgetsumme.
- **Vorlagen:** Erstausstattung, Kliniktasche, Behördenwege; alle änderbar.
- **Zeiträume:** Mutterschutz, Papamonat, Karenz je Person, in der Liste „Karenz“ und im Kalender.
- **Fragen:** laufend sammeln und einem Termin zuordnen; ohne Zuordnung erscheinen sie beim nächsten Arzttermin zum Abhaken.
- **Notizen und Dokumente:** alles ohne eigenen Termin, auch Fotos und PDFs.
- **Import:** Einträge aus einer JSON-Datei (Format: `Import.kt`), mit Vorschau. Eigene Eingaben haben Vorrang.
  Persönliche Importdateien gehören nicht ins Repo.
- **Papierkorb:** 30 Tage, einzeln oder ganz endgültig löschbar; Dateien verschwinden dann auch aus der Dropbox.
- **Automatische Sicherung:** wöchentlich alle Einträge nach `Sicherungen/` in der Dropbox, vier Stände reihum. Zurückholen in den
  Einstellungen; seither Neues bleibt.
- **Export:** alle Einträge, Fotos und PDFs in einer ZIP-Datei (Format: `Backup.kt`), unverschlüsselt. Übernahme in den
  Einstellungen oder bei der Einrichtung, z. B. von Sprout Debug nach Sprout. Je Feld gewinnt die jüngere Eingabe.
- **Zuerst:** Kontakte, Notizen. **Nach der Geburt:** Impfungen, Wachstum.

## 4. Kalender und Benachrichtigungen

- Zeitleiste nach SSW mit Zeitfenstern als Balken, dazu eine Monatsansicht.
- Einzelne Termine lassen sich per Knopfdruck in den Google Kalender übernehmen.
- Fristen: bei Fensterbeginn sowie 14, 7 und 2 Tage vor Ende, solange nichts vereinbart ist.
- Termine: 1 Tag und 2 Stunden vorher.
- Pro Handy einstellbar, Ruhezeit 21–8 Uhr, neutraler Text auf dem Sperrbildschirm.
- Änderungen der anderen Person werden regelmäßig abgefragt, meist innerhalb von 15–60 Minuten.

## 5. Dropbox und Dateien

- Beide Handys nutzen dasselbe Dropbox-Konto. Jedes meldet sich selbst an und hat einen eigenen, einzeln widerrufbaren Zugang.
- Zugriffstyp der Dropbox-Apps: **App folder**. Sprout erreicht nur `Apps/<Name der Dropbox-App>`, nicht die übrige Dropbox.
- Die Anmeldung lässt sich auf einem anderen Gerät bestätigen, damit das Passwort nicht auf das zweite Handy muss.
- Anmeldung per OAuth mit PKCE, ohne App-Secret. [Einrichtung](DROPBOX-EINRICHTEN.md)
- **Keine zusätzliche Verschlüsselung.** Wer Zugang zum Dropbox-Konto hat, kann die Dateien lesen.
- Jedes Handy meldet sich selbst an, es werden keine Zugänge übertragen (kein QR-Code). „Trennen“
  widerruft den Zugang dieses Handys auch bei Dropbox.
- Zugangsdaten liegen auf dem Handy geschützt und sind von Android-Backups ausgenommen.
- Eine Datei kann bei mehreren Einträgen hängen und liegt trotzdem nur einmal in der Dropbox. Gleiche Dateien erkennt die App am
  Inhalt und verknüpft sie, statt sie nochmals hochzuladen.
- Erlaubt sind Fotos und PDFs, keine Videos. Original in Dropbox (`Fotos`, `Dokumente`), verkleinerte
  Version in der App und unter `Vorschau`. Das Original lädt die App erst beim Öffnen.
- Gelöschte Dateien, auch die gelöschter Einträge, verschwinden nach 30 Tagen aus der Dropbox.
- Upload-Limits:

  | Grenze | Wert |
  |---|---|
  | Foto | 20 MB |
  | PDF | 20 MB |
  | Dateien je Eintrag | 10 |
  | Gesamt | 1 GB, Warnung ab 80 % |

- Konflikte: feldweise zusammenführen; beim selben Feld gilt die letzte Änderung.
- Gelöschtes bleibt 30 Tage im Papierkorb.

## 6. Versionen und Updates

| | Release | Debug |
|---|---|---|
| Name | Sprout | Sprout Debug |
| Symbol | grün | orange |
| Installation | eigene App | eigene App, parallel installierbar |
| Dropbox | eigener Bereich | eigener Bereich, nur Testdaten |
| Signatur | privater Schlüssel, GitHub-Secret | fester Debug-Schlüssel |
| Entsteht | bei Versions-Tag, nach Freigabe | bei jedem Push |

- Beide lassen sich jeweils über ihre ältere Version installieren.
- **Verteilung (Änderung zur ursprünglichen Idee):** Die APK liegt in den GitHub Releases statt in
  Dropbox. Ohne Verschlüsselung könnte ein in GitHub hinterlegtes Dropbox-Token alle Fotos und
  Befunde lesen. Da das Repository öffentlich ist, braucht die App für Updates gar kein Token.
- Die App prüft regelmäßig auf neue Versionen, benachrichtigt beide Handys und startet nach
  Bestätigung die Installation.
- Die Google-Registrierung (eingeschränkte Verteilung) folgt, kurz bevor sie nötig wird.

## 7. Design

- Dunkles Design mit Grüntönen als Standard, helles wählbar.
- Vier Bereiche: **Heute** (Woche, nächster Termin, wichtigste Aufgaben, neue Dateien), **Plan** (Zeitstrahl, Monat,
  Vorsorge), **Listen** (Besorgungen, Aufgaben, Fragen), **Akte** (Dateien, Nachweise, Karenz und Geld, Kontakte,
  Notizen). Einstellungen hinter dem Zahnrad, Suche in jedem Bereich.
- Vorsorge nach Dringlichkeit (vereinbart, jetzt möglich, nächste 8 Wochen), Späteres und Erledigtes zugeklappt.
- Zeitstrahl stufenlos verschiebbar, Zeilen behalten ihre Höhe; Monat zum Wischen. Plus-Knopf: Termin oder Aufgabe.
  Termine mit „Arzttermin“ erscheinen auch in der Vorsorge.
- Zeitstrahl als Balkenplan: sechs Monate, Antippen vergrößert einen Monat; Linien bei „Heute“ und beim Geburtstermin.
- Filter „Nur meine“ für Heute und Listen; Formulare trennen Pflichtangaben von „Optional“.
- Nach der Geburt zeigt „Heute“ das Alter und die nächsten Untersuchungen und Impfungen des Kindes.
- Prüfung von Schutzfrist, Papamonat, Karenz und Kinderbetreuungsgeld, siehe [KARENZ.md](KARENZ.md).
- Selbsterklärend: kurze Erklärung beim ersten Besuch jedes Bereichs, Hilfeseite in der Akte, „Rückgängig“ nach Abhaken und Löschen.
- Widget mit Woche und nächstem Termin.
- Hinweise beim Eingeben, auf „Heute“ und als Benachrichtigung: Termin außerhalb des Zeitfensters, Mindestabstand bei Impfungen,
  verstrichene Zeiträume, gesetzliche Fristen, knapp aufeinanderfolgende Termine, Karenzplan. „Geklärt“ blendet einen Hinweis aus.
- Besorgungen nach Zeitpunkt: vor der Geburt, erste Wochen, ab etwa 6 Monaten, ab etwa 9–12 Monaten.
- Impfungen mit Zeitfenster und Mindestabstand zur Vordosis, siehe [IMPFUNGEN.md](IMPFUNGEN.md).
- Notfallnummern ohne Internet, oben rechts auf „Heute“.

## 8. Tests in GitHub Actions

- Unit-Tests: SSW- und Fristenberechnung, Sync-Konflikte, Limits, Erinnerungszeiten.
- Emulator-Tests: Hauptabläufe, Benachrichtigungen, Update von alter auf neue Version.
- Prüfung von Signatur, App-ID und Versionsnummer jeder APK.
- Kurze Checkliste für den Test auf den echten Geräten.

## 9. Reihenfolge

1. Termine, Fristen, Besorgungen, Checklisten, Sync, Benachrichtigungen, Updates
2. Fotos und PDFs
3. Wachstum (Impfungen sind seit dem neuen Layout enthalten)
4. Eventuell: Startbildschirm-Widget
