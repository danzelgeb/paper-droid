# Paper Droid – Umsetzungsstand

Android-Umsetzung der Spezifikation in [`spec/`](spec/) (Swift-Paperless-Nachbau für Paperless-ngx).
Stand: 2026-12-01.

## Vereinbarter Rahmen

- **Paket / Name:** `dev.danzel.paperdroid` / „Paper Droid“
- **Umfang erste Ausbaustufe:** Online-Version mit Cache. Die volle Offline-Sync-Engine
  (02-architektur §5) folgt danach.
- **Bewusst weggelassen:** Tip Jar, Wechsel des App-Icons, anonyme Telemetrie
- **Toolchain:** Android SDK unter `~/Android/Sdk`, JDK 17, Gradle 8.14.3, AGP 8.11, Kotlin 2.2,
  compileSdk 36, minSdk 26

## Architektur

| Modul | Inhalt |
|---|---|
| `:core:model` (reines Kotlin) | Domain-Modelle mit tolerantem JSON, Filterzustand ↔ Filterregeln ↔ Query-Parameter, Custom-Field-Query-Baum, Sortierung, Feature-Gates, Objekt-Berechtigungen, Tasks (beide API-Formen), Deep-Link-Parser, Monetary-Format, Dateinamensregel |
| `:core:network` (reines Kotlin, OkHttp) | API-Client: Header, Token- und CSRF-Auth, Versionserkennung inkl. 406-Neuprüfung, GET-Retry, Fehlerklassifikation, Paging mit Schema-Fix für `next`, alle Endpunkte, Request-Bodies, Login-Probe, Passwort-Login mit TOTP, OIDC/PKCE |
| `:core:data` (Android) | Room-Cache (Server, Stammdaten, Dokumente, `query_order`/`query_meta`, Notizen, Datei-Index), verschlüsselter Speicher für Tokens und Zertifikate (Keystore AES-GCM), `ConnectionManager`, `ServerSession` (Repository: Lesen aus der DB, Schreiben erst an den Server), Datei-Cache mit ETag/304 und LRU-Budget von 500 MB, `NetworkMonitor` |
| `:app` (Compose, Material 3) | alle Screens, Navigation, manueller DI-Container (`AppContainer`) |

Zwei Abweichungen vom ursprünglichen Plan:
- Es gibt **eine** Modellschicht statt getrennter Wire- und Domain-Klassen. Wo Server-Formen variieren, bleibt das Roh-JSON erhalten.
- Statt Hilt kommt ein manueller DI-Container zum Einsatz, und Room liegt in `:core:data` statt in einem eigenen Modul.

## Fertig

### Phase 0–1: Grundlage, Netzwerk und Modell
- [x] Projektgerüst, Gradle-Wrapper, Version-Catalog
- [x] Komplette Filterlogik nach 04-filter
  - alle Regeltypen 0–50
  - Kodierung für Legacy- und Tantivy-Suche, inklusive Einfalten relativer Datumsbereiche in `query`
  - Rundlauf Regeln → Zustand → Regeln ohne Verlust unbekannter Regeln
- [x] Feature-Gates nach 03 §1.4
- [x] Alle benötigten Endpunkte aus 03 §2

### Phase 2: Login und mehrere Server
- [x] Willkommensseite
- [x] Login-Bildschirm
  - Server-URL mit https/http-Umschalter und 1 s Debounce
  - Probe der API-Versionen 10 bis 3
  - Fehlertexte mit Hinweisen
  - erweiterte Optionen: eigene Header, mTLS-Zertifikat
- [x] Anmeldemethoden: Passwort mit TOTP, API-Token, ohne Anmeldung, **OIDC/SSO** (Custom Tab, PKCE, TOTP nach OIDC)
- [x] Verifikation über `/api/ui_settings/`; App-Titel wird als Anzeigename übernommen
- [x] Re-Authentifizierung: 401 markiert den Server als „needs auth“, ein Banner führt zum Reauth-Screen
- [x] Mehrere Server: wechseln, hinzufügen, trennen (löscht Token, Cache und Dateien)

### Phase 3: Dokumentliste und Filter
- [x] Liste mit Thumbnails (authentifizierter Coil-Loader, 200-MB-Cache), Tags mit Luminanz-Textfarbe, Metadaten
- [x] Infinite Scroll mit 250er-Seiten, Platzhalterzeilen, Pull-to-Refresh, Leer- und Fehlerzustände
- [x] Saved-View-Auswahl im Titel
- [x] „Ansicht geändert“ mit Speichern / Neu speichern / Verwerfen
- [x] Suche mit Modi Titel, Titel & Inhalt und Erweitert
- [x] Filterleiste mit allen Sheets: Tags (ODER/UND mit Ausschluss), Korrespondent, Dokumenttyp, Speicherpfad, Eigentümer, ASN, Datum (relativ oder Von–Bis), Custom-Field-Baum-Editor, Duplikate (gegated), Sortierung inkl. Custom Fields
- [x] Swipe-Aktionen (Inbox-Tags entfernen, Löschen mit Bestätigung) und Kontextmenü
- [x] Berechtigungsprüfung global und pro Objekt
- [x] Offline-Banner, automatischer Retry bei Netz- oder VPN-Wechsel
- [x] Zwei-Spalten-Layout ab 840 dp (Tablet, Foldable)

### Phase 4: Dokumentdetail
- [x] PDF-Viewer über `PdfRenderer`
  - Zoom mit zwei Fingern, Doppeltipp zum Zurücksetzen, Seitenanzeige
  - **Suche im PDF** mit Hervorhebung und vor/zurück (ab Android 15)
- [x] Bilder inline; andere Dateitypen über „Mit App öffnen“
- [x] Datei-Cache: vorhandene Datei wird sofort gezeigt, im Hintergrund per ETag-Prüfung aktualisiert, Fortschrittsbalken
- [x] Metadaten-Panel als Bottom Sheet; jedes Feld hat ein eigenes Edit-Sheet. Gespeichert wird per PATCH des ganzen Dokuments.
  - Titel
  - Tags (Baum, Quick-Add, Vorschläge)
  - Korrespondent, Dokumenttyp, Speicherpfad (Quick-Add, Vorschläge)
  - Datum (mit Vorschlägen)
  - ASN (nächste freie ASN, Hinweis bei bereits vergebener ASN)
  - Eigentümer, Berechtigungen
  - Custom Fields mit typabhängigen Editoren; unbekannte Typen werden nur angezeigt
- [x] Notizen, Metadaten, Share-Links (anlegen, kopieren, löschen), Duplikate
- [x] Teilen von Original oder Archiv mit der Dateinamensregel; Web-Link und App-Link kopieren
- [x] Löschen
- [x] Hinweise bei nur lesendem Zugriff

### Phase 5: Hochladen
- [x] Quellen: Kamera-Scan (ML Kit Document Scanner), Dateien (Mehrfachauswahl), Fotos, Teilen aus anderen Apps (`SEND` und `SEND_MULTIPLE`; Ersatz für die iOS-Share-Extension), Quick-Action „Scannen“
- [x] Upload-Formular
  - Vorschau der Datei
  - Option „Dateiname als Titel“
  - alle Felder inkl. Custom Fields (gegated)
  - Standard-Upload-Tags pro Server werden vorausgewählt
  - mehrere Dateien nacheinander mit „(2 / 5)“ im Titel
  - Erfolgs-Overlay; HTTP 413 wird gesondert gemeldet
- [x] Tasks
  - Anzeige in der Toolbar
  - Polling, solange Tasks aktiv sind
  - Meldung bei Fehlschlag oder Duplikat
  - Task-Liste mit Quittieren (einzeln und alle); Antippen öffnet das Dokument

### Phase 6: Einstellungen
- [x] Präferenzen: Sortierung, Suchmodus, Löschbestätigung, Detail-Leiste, Filterleiste (Reihenfolge und Sichtbarkeit)
- [x] Verbindungen mit Details: Versionen, Update-Hinweis, Standard-Upload-Tags, Aktivieren, Neu anmelden, Trennen
- [x] Stammdatenverwaltung für Tags (Farbe, Inbox, Eltern-Tag, Baumansicht), Korrespondenten, Dokumenttypen, Speicherpfade (Template), Saved Views (Sichtbarkeit, Sortierung, Berechtigungen)
  - Matching-Optionen, Eigentümer und Berechtigungen beim Anlegen
  - Einträge bleiben sichtbar, bis das Löschen bestätigt ist
  - Custom Fields nur lesend
- [x] Papierkorb: wiederherstellen, endgültig löschen, leeren
- [x] Berechtigungsmatrix des aktuellen Benutzers
- [x] Import von mTLS-Zertifikaten aus PKCS#12-Dateien
- [x] Speicherübersicht und „Cache leeren“ (Server-Verbindungen bleiben erhalten)

### Phase 7: Integrationen
- [x] **ASN-Barcode-Live-Scanner** (05 §6): CameraX + ML Kit Barcode (gebündeltes Modell), Button in der Toolbar
  - drei ASN-Muster (`AsnBarcode` in `:core:model`); Präfix aus `/api/config/`, Server-Host mit optionalem Port
  - Overlay-Karten mit Thumbnail/Titel bzw. „Keine ASN“, „Kein Dokument mit dieser ASN“, Fehler; Haptik bei Treffer
  - Antippen öffnet das Dokument; die Kamera stoppt dabei automatisch (lifecycle-gebunden)
- [x] **App-Sperre**: BiometricPrompt (Biometrie oder Geräte-PIN), Sperrbildschirm, `FLAG_SECURE` solange aktiv
  - sperrt beim Kaltstart und nach mehr als 10 s im Hintergrund. Die Schonfrist verhindert erneutes Entsperren nach Datei-Picker, Scanner oder Custom Tab
  - Einschalten nur möglich, wenn eine Displaysperre eingerichtet ist; fällt sie später weg, entsperrt die App, statt sich auszusperren
- [x] Teilen-Intent: Serverauswahl im Upload-Formular (wechselt nicht den aktiven Server), kurzer Stammdaten-Refresh, Hinweis „Login abgelaufen“ mit „Neu anmelden“, Hinweis „Nicht angemeldet“ (die Dateien bleiben bis nach dem Login vorgemerkt)
- [x] **Upload ohne Oberfläche** (Gegenstück zu App Intents): `IntentUploadActivity`, Aktion `dev.danzel.paperdroid.action.UPLOAD`
  - Extras: Datei per `data`/`EXTRA_STREAM`, `server` (ID, Host oder user@host), `title`, `document_type`, `correspondent`, `tags` (IDs oder Namen, kommagetrennt)
  - Ergebnis: `RESULT_OK` mit `task_id` bzw. `RESULT_CANCELED` mit `error`, dazu ein Toast
  - **standardmäßig aus**, Schalter in den Einstellungen, weil sonst jede installierte App unbemerkt hochladen könnte
- [x] Deep Links `x-paperless://v1/…`: `document` (mit `edit=` für Feld oder Notizen), `scan`, `clear_filter`, `open_filter/…`, `close_filter`, `set_filter` mit allen Parametern, Serverwechsel über `server=`, Fehlermeldungen
- [x] OIDC/SSO (siehe Phase 2)

## Tests und Verifikation

| Was | Ergebnis |
|---|---|
| `:core:model` Unit-Tests (Filter, Modelle, Deep Links, ASN-Muster) | 28/28 grün |
| `:app` Unit-Test (Namensauflösung beim Intent-Upload) | 1/1 grün |
| `:core:network` gegen MockWebServer (Header, 406-Neuprüfung, Paging, CSRF, Fehler, PATCH-Body, Multipart, Login) | 10/10 grün |
| `LiveServerIT` gegen echten **Paperless-ngx 3.5.1** (Docker) | grün. Geprüft: Login, Versionen, Stammdaten-CRUD, Upload mit Task, Filterliste, PATCH, ASN, Notizen, Download mit ETag/304, Share-Links, Saved-View-Rundlauf, Papierkorb |
| `assembleDebug` | erfolgreich |

Den Live-Test führst du so aus:

```sh
PAPERLESS_IT_URL=http://localhost:18000 PAPERLESS_IT_TOKEN=<token> ./gradlew :core:network:test --tests '*LiveServerIT*'
```

Beachte zwei Punkte:
- Benutze `localhost`, nicht `127.0.0.1`, sonst antwortet Django wegen `ALLOWED_HOSTS` mit 400.
- `/api/token/` drosselt auf etwa einen Login pro Minute. Gib deshalb einen Token mit.

**Nicht verifiziert:** Die App lief noch auf **keinem Gerät und keinem Emulator**, weil auf dem Rechner zu wenig RAM frei war. Die Compose-UI ist bisher nur kompiliert, nicht interaktiv getestet. Ungetestet sind auch OIDC gegen einen echten Identity-Provider, mTLS, der ML-Kit-Dokumentscanner (braucht Google Play Services), der ASN-Kamera-Scanner, die App-Sperre und der Intent-Upload.

## Von dir zu entscheiden

1. **Upload per Intent standardmäßig aus?** Derzeit aus und nur über einen Schalter in den Einstellungen aktivierbar, weil sonst jede installierte App unbemerkt Dateien auf den Server laden kann. Alternativen: standardmäßig an oder Schutz über eine eigene Berechtigung. Eine eigene Berechtigung können Tasker & Co. allerdings meist nicht anfordern.
2. **Schonfrist der App-Sperre:** Derzeit sperrt die App erst nach mehr als 10 s im Hintergrund, damit Datei-Picker, Scanner und Custom Tabs nicht jedes Mal eine Entsperrung auslösen. Die Spec verlangt eine Entsperrung nach jeder Rückkehr. Soll es bei 10 s bleiben, einen anderen Wert geben oder einstellbar sein?
3. **Wann kommt Phase 8 (Offline und Sync)?** Laut Absprache erst auf ausdrücklichen Wunsch. Die Alternative wäre, zuerst die Punkte unter „Qualität und Feinschliff“ abzuarbeiten (Gerätetest, strings.xml, Release-Build, CI).
4. **Gerätetest:** Auf diesem Rechner sind nur etwa 1,5 GB RAM frei, zu wenig für einen Emulator. Möglich wären ein echtes Gerät per USB/ADB, RAM freimachen oder ein anderer Rechner.

## Offen

### Phase 8: Offline und Sync (02-architektur §4–5)
- [ ] Sync-Engine mit den Phasen elements → reconcile (Löschabgleich, Delta über Wasserzeichen, Mitgliedschaft) → seed → fill → files
- [ ] WorkManager-Jobs für leichte und schwere Syncs, auch für inaktive Server
- [ ] Offline-Modi „Zuletzt angesehen“ und „Gesamte Bibliothek“; Sync über Mobilfunk; Low-Data-Modus
- [ ] „Offline behalten“ für einzelne Dokumente und Saved Views, inkl. der virtuellen Ansicht
- [ ] Bildschirm „Offline & Sync“: Fortschritt, Fehler, Speicher, Datenmenge pro Kategorie
- [ ] Lösch-Log gegen Wiederauftauchen von Dokumenten, Reparatur-Walk, Aufräumen von Ad-hoc-Abfragen
- [ ] Lokale Filterauswertung, damit geänderte Dokumente sofort aus nicht mehr passenden Listen verschwinden. Bisher wird stattdessen Seite 1 neu geladen.

### Phase 9: Nebensachen
- [ ] Netzwerkscanner über eSCL/AirScan (05 §5): NSD-Discovery, Fähigkeiten, Scan-Jobs, Seiten zu einem PDF zusammenführen
- [ ] Logs anzeigen und exportieren; Hosts und Tokens in Logs maskieren
- [ ] What's New / Release Notes
- [ ] Datentransfer-Statistik: `TransferListener` ist vorbereitet, aber noch nicht angebunden
- [ ] Ladebildschirm mit Timeout und den Optionen „Server wechseln“ / „Abmelden“
- [ ] Hinweis auf eine Doku-Seite bei Fehlern

### Qualität und Feinschliff
- [ ] **Test auf Gerät oder Emulator**, danach UI-Fehler beheben (höchste Priorität)
- [ ] Screenshot- oder UI-Tests der Compose-Screens (z. B. Roborazzi oder Paparazzi)
- [ ] Texte nach `strings.xml` auslagern (derzeit hart auf Deutsch im Code), dann weitere Sprachen
- [ ] Release-Build: R8/ProGuard-Regeln für kotlinx.serialization und Room, Signierung, App-Icon
- [ ] CI-Workflow (Forgejo Actions): `./gradlew test assembleDebug`
- [ ] Bekannte Vereinfachungen:
  - Saved-View-Filterregeln lassen sich nur über die Dokumentliste ändern
  - Bei Custom Fields vom Typ Dokumentlink zeigen bestehende Links nur `#ID` statt des Titels
  - Der Legacy-Deep-Link `edit=true` öffnet nur das Dokument

## Testserver

Für den Live-Test laufen lokal die Docker-Container `pd-paperless` und `pd-redis` im Netz `pd-test`,
Port `127.0.0.1:18000`, Login `admin` / `admin123`. Aufräumen:

```sh
docker rm -f pd-paperless pd-redis && docker network rm pd-test
```
