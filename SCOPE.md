# Fotos zu PDF – Umfang Version 1.0

Muster wie Video-Teiler: GitHub-Build (Actions), Gratis-Version mit AdMob-Banner, später Google Play.

## Enthalten in 1.0

**Kern**
- Mehrere Fotos auswählen (System-Fotoauswahl, keine Speicher-Berechtigung nötig), bis 100 Stück
- Fotos aus der Galerie per „Teilen" an die App übergeben
- Liste mit Vorschau: nach oben/unten verschieben, um 90° drehen, entfernen
- Seitenformat: **A4 mit Rand** (Hoch-/Querformat automatisch je Foto) oder **Bildgröße** (Seite = Foto)
- Qualität: Hoch / Mittel / Klein (Auflösung + JPEG-Stufe; Standard Mittel)
- Eigener Dateiname (Vorgabe: `Fotos_JJJJMMTT_HHMM`); optional „Ordner und Namen beim Speichern selbst wählen“ (Systemdialog „Speichern unter“)
- PDF wird in **Downloads** gespeichert; danach **Teilen** oder **Öffnen**
- Datenschutz eingebaut: Fotos werden neu kodiert, EXIF/Standort/Kameradaten landen **nicht** im PDF; das PDF enthält keine Metadaten (Autor, Programm usw.)
- Verarbeitung ein Foto nach dem anderen → auch große Stapel ohne Speicherprobleme; alles lokal, kein Upload

**Dokument scannen (Kachel im Startmenü und im PDF-Bildschirm)**
- Google-Dokumentenscanner (ML Kit): Kamera, automatische Randerkennung, Zuschnitt, Entzerren, Galerie-Import, bis 30 Seiten
- Die Seiten landen direkt in der PDF-Liste (sortieren, drehen, PDF erstellen)
- Läuft über die Google-Play-Dienste, keine eigene Kamera-Berechtigung nötig

**Foto zuschneiden (Kachel im Startmenü)**
- Ein Foto wählen (oder aus der Galerie teilen), Ausschnitt mit einem Finger verschieben, mit zwei Fingern zoomen
- Formate: Frei (Ränder ziehen), Original, 1:1, 4:3, 3:2 (10×15), 4:5 (Instagram), 16:9, 9:16 (WhatsApp-Status), Passbild 35×45, A4
- Hoch/Quer umschalten, um 90° drehen
- Rahmen: Kein / Dünn / Mittel / Breit, 7 Farben (Weiß, Creme, Schwarz, Gold, Tannengrün, Braun, Rot); Vorschau = Ergebnis
- Speichern als JPEG in „Bilder/Fotos zu PDF“ (volle Auflösung bis 3000 px), danach Teilen oder direkt „In PDF“

**Collage & Text (Kachel im Startmenü)**
- Bis zu 6 Fotos wählen (oder 1 Foto nur beschriften); Anordnungen: 1 Foto, 2 neben-/übereinander, 3 (eins groß / nebeneinander), 4 und 6 im Raster
- Feld in der Vorschau antippen: Foto tauschen
- Format (1:1, 4:5, 5:4, 3:2, 2:3, 16:9, 9:16, A4 hoch), Abstand, Hintergrundfarbe
- Beschriftung: Text oben/Mitte/unten, Größe, 4 Farben
- Speichern als JPEG (lange Seite 2400 px) in „Bilder/Fotos zu PDF“, danach Teilen oder „In PDF“; alles lokal

**Werbung / Rechtliches**
- AdMob-Banner am Fuß, immer sichtbar (Platz ist fest reserviert)
- Google-Einwilligungsabfrage (UMP) beim Start, Eintrag „Werbe-Einstellungen" erscheint, wo vorgeschrieben
- Hinweis-Dialog „Kostenlos dank Werbung“ beim ersten Start, vor der Google-Zustimmungsabfrage
- Hinweis „Eine Idee von autoknigge.de" (Link) und Link „Datenschutz"
- Nur Deutsch; Aussehen wie Video-Teiler (Kopfkachel, Farbverlauf-Kacheln mit Goldrand, gleiche Fußzeile mit Datenschutz · Impressum · Werbe-Einstellungen)

**Build**
- GitHub Actions: APK bei jedem Push, Release-Anhang bei Tag (z. B. `1.0`)
- Optional signiert (Secrets), dann zusätzlich AAB für den Play Store

## Bewusst nicht in 1.0
- Gesichter verpixeln (geplant 1.1, passt in den Foto-Editor)
- Pro-Version / App-Start-Anzeige (noch nicht entschieden, siehe README)
- Eigene Kamera-Aufnahme für Fotos, Filter, Helligkeit/Korrekturen, Text/Sticker, PDF-Passwort, Texterkennung, Drag-and-drop-Sortierung
- Mehrsprachigkeit

- Collage: Trennlinien verschiebbar, Foto-Ausschnitt ziehen/zoomen (bis 4-fach), 13 Schriftarten (9 mitgeliefert, OFL); Text frei verschiebbar, Größe per Zwei-Finger-Geste, Stil: Weiß auf Schwarz, Schwarz auf Weiß, Weiß, Schwarz.
