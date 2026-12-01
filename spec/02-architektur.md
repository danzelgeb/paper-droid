# 02 – Architektur

Beschreibt die Zielarchitektur auf Verhaltensebene. Die Modulgrenzen sind eine Empfehlung, die sich
im Original bewährt hat; wichtig sind die **Regeln und Invarianten**.

---

## 1. Module / Schichten

```
┌───────────────────────────────────────────────────────────────┐
│ App-Target (SwiftUI-Screens, App-Lifecycle, Deep Links,        │
│ Login, Hintergrundtasks, App Intents)                          │
│ Share-Extension-Target (eigenes UI, nutzt dieselben Module)    │
├───────────────────────────────────────────────────────────────┤
│ AppViews   – wiederverwendbare Views (Filter-Sheets, Editoren,  │
│              Zellen, Upload-Formular, Einstellungen-Teile)     │
├───────────────────────────────────────────────────────────────┤
│ AppShared  – DocumentStore (zentraler UI-State), Verbindungs-   │
│              verwaltung, Server-Sessions, Caching-Repository,  │
│              Sync-Engine, Datei-Downloader, Fehler, Telemetrie │
├──────────────┬───────────────┬────────────────┬───────────────┤
│ Networking   │ Persistence   │ Scanning       │ DataModel     │
│ API-Client,  │ SQLite-Cache, │ eSCL-Scanner   │ reine Domain- │
│ OIDC, Fehler │ Migrationen,  │ Discovery/Scan │ Typen, Filter,│
│              │ Beobachtung   │                │ Sync-Planung  │
├──────────────┴───────────────┴────────────────┴───────────────┤
│ Common – Keychain, Settings-Store, Datums-Codierung, Versionen,│
│ Content-Store (Dateiablage), Hilfstypen                        │
└───────────────────────────────────────────────────────────────┘
```

Leitlinien:
- **DataModel** ist plattformneutral und gut testbar (Filter→Regeln, Regeln→Filter, Sync-Planung,
  Berechtigungslogik). Entscheidungen leben hier; ausführender Code in AppShared.
- **Networking** kennt nur HTTP + Wire-Modelle (snake_case-Structs) und mappt auf Domain-Typen.
  Wire-Modelle werden nie direkt im UI benutzt.
- Ein **Repository-Protokoll** abstrahiert alle Serveroperationen. Implementierungen:
  - `ApiRepository` – direkt gegen die API.
  - `CachingRepository` – umhüllt ApiRepository, schreibt alles in die lokale DB, liest offline
    aus der DB.
  - `PreviewRepository` / `TransientRepository` / `NullRepository` – Demo-Modus, Tests, Previews.
- Die Share-Extension und der Shortcut nutzen denselben Stack (gleiche DB in der App Group,
  gleiche Keychain-Access-Group), aber ohne langlaufende Syncs.

---

## 2. Zentrale Laufzeitobjekte

| Objekt | Aufgabe |
|---|---|
| **ConnectionManager** | Liste der gespeicherten Server (`StoredConnection`), aktiver Server, Token lesen/schreiben (Keychain), Migration aus Altformaten |
| **ServerSessionRegistry** | Hält pro Server eine **ServerSession** (lazy). Auch inaktive Server haben eine Session, damit sie im Hintergrund synchronisieren können |
| **ServerSession** | Baut das Repository für genau einen Server, serialisiert dessen Sync-Schritte (jeder Schritt hat einen "Slot": parallele Aufrufer teilen sich einen laufenden Lauf), führt Drosselung (Reconcile ≈ alle 5 min, außer erzwungen) und "Heal"-Logik |
| **DocumentStore** | Beobachtbarer UI-State des **aktiven** Servers: Stammdaten (aus DB beobachtet), Benutzer, Berechtigungen, UI-Settings, Event-Bus (`repositoryWillChange`, Dokument geändert/gelöscht …), Upload, Task-Polling |
| **SyncEngine** | Sweep über alle **inaktiven** Server (Drossel 15 min) bzw. alle Server im Hintergrundtask; plant per `SyncPlan` |
| **LibraryFileDownloader** | Hintergrund-`URLSession` für massenhafte PDF-Downloads (Gesamte Bibliothek, Offline behalten) |
| **NetworkMonitor** | Pfadstatus (offline, teuer/Mobilfunk, Low Data Mode, VPN-Wechsel) |
| **ErrorController** | Präsentiert Fehler als Toasts/Alerts, unterdrückt Duplikate |
| **TelemetryService** | Opt-in-Zähler + täglicher Versand |

---

## 3. Netzwerkschicht – Regeln

(Endpunkte und Formate: [03-api.md](03-api.md).)

1. **Basis-URL-Ableitung** aus der Benutzereingabe: Schema übernehmen (nur http/https, sonst
   Fehler), sonst `https://` voranstellen; abschließende `/` entfernen; Host muss nicht leer sein.
   Die gespeicherte Basis-URL ist die Server-Wurzel (inkl. evtl. Unterpfad), die API liegt unter
   `{base}/api/`.
2. **Jeder Pfad endet mit `/`**, doppelte `/` werden normalisiert, Query-Parameter danach.
3. Jede API-Anfrage trägt:
   - `Authorization: Token <token>` (wenn Token vorhanden), sonst CSRF-Header (s. API-Doku).
   - `Accept: application/json; version=<apiVersion>`.
   - alle benutzerdefinierten Header der Verbindung.
   - Client-Zertifikat via `URLSession`-Delegate bei `NSURLAuthenticationMethodClientCertificate`
     (Identität inkl. Leaf-Zertifikat).
4. **Versionserkennung** beim Aufbau, mit gespeicherten "known versions" für sofortige
   Einsatzbereitschaft und Hintergrund-Neuprüfung. Bei **406** wird einmalig neu geprüft und der
   Request mit korrigierter Version wiederholt (Single-Flight: parallele 406er teilen sich eine
   Prüfung).
5. **Retry**: Nur GET/HEAD werden genau einmal wiederholt, und nur bei `timedOut` oder
   `networkConnectionLost` (tote Pooled-Connection nach Standby/VPN-Wechsel).
6. Caching: API-Daten immer `reloadIgnoringLocalCacheData`; Thumbnails `returnCacheDataElseLoad`.
7. JSON-Decoding großer Antworten abseits des Main-Threads.
8. **Fehlerklassifikation** (`RequestError`): `invalidRequest`, `invalidResponse`,
   `unauthorized(body)`, `forbidden(body)`, `unsupportedVersion`, `unexpectedStatusCode(code, body)`,
   Transportfehler (offline, Host unbekannt, Timeout, Verbindung verloren, TLS, Local Network denied)
   – inkl. Momentaufnahme des Netzwerkpfads zum Fehlerzeitpunkt. `403` beim Listen-Paging wird zu
   "Ressource X verboten" mit Ressourcentyp.
9. **Datentransfer-Statistik**: Wire-Bytes (aus Task-Metriken, nicht dekodierte Länge) je Kategorie
   (API, Thumbnails, Dokumente, Hintergrund-Bibliothek, Sonstiges).
10. **Logging**: Hosts in Release-Logs anonymisieren (`example.com`), Tokens/Header maskieren.

---

## 4. Offline-Cache (Persistenz)

### 4.1 Speicherorte (App Group Container)
- `Library/Application Support/Database/swift-paperless.sqlite` – die Datenbank.
- `Library/Application Support/ContentStore/` – heruntergeladene Dateien (Archiv, Original,
  komprimierte Volltexte), Schlüssel = (Server-ID, Versions-ID, Art).
- `Library/Caches/…` – Thumbnail-Varianten, Bild-Pipeline-Cache.
- Settings in geteilten `UserDefaults` der App Group; Tokens und mTLS-Identitäten in der Keychain
  (`kSecAttrAccessibleAfterFirstUnlock`, damit Hintergrundtasks lesen können).

### 4.2 Schema (logisch; alle Tabellen mit `server_id` als Partition)

| Tabelle | Schlüssel | Inhalt |
|---|---|---|
| `server` | `id` (UUID) | URL, friendly_name, identity, user (JSON), extra_headers (JSON), needs_auth, offline_browsing_mode, sync_over_cellular, api_version, backend_version, auth_method |
| `tag`, `correspondent`, `document_type`, `storage_path`, `saved_view`, `custom_field`, `user`, `user_group` | (server_id, id) | `name` + komplettes Domain-Objekt als JSON (`data`) |
| `ui_settings`, `server_configuration` | server_id | Singleton-JSON (inkl. Berechtigungsmatrix) |
| `document` | (server_id, id) | title, asn, modified, notes_count, current_version_id, **projection_level** (wie vollständig: Skelett / Liste / voll), detail_fetched_at, `data` (JSON) |
| `query_order` | (server_id, query_key, position) | Reihenfolge der Dokument-IDs pro Abfrage; unique (server_id, query_key, remote_id); Zeilen dürfen auf (noch) fehlende Dokumente zeigen |
| `query_meta` | (server_id, query_key) | total_count, filled_at, viewed_at, order_generation/basis (Veraltet-Erkennung) |
| `document_note` | (server_id, document_id) | Notizen-JSON |
| `file_metadata` | (server_id, version_id) | `/metadata/`-Antwort + document_modified |
| `file` | (server_id, version_id, kind) | Index der Dateien im ContentStore: document_id, size, modified, checksum, stored_at, last_accessed_at |
| `kept_offline` | (server_id, document_id, saved_view_id) | "Offline behalten"-Markierungen (saved_view_id 0 = einzeln) |
| `kept_offline_view` | (server_id, saved_view_id) | offline behaltene Saved Views |
| `default_upload_tag` | (server_id, tag_id) | Standard-Upload-Tags |
| `server_sync_state` | server_id | delta_watermark, library_coverage_at, last_reconcile_at, last_successful_sync_at |
| `query_sync_error` | (server_id, query_key) | letzte Fehlermeldung je Abfrage (für Offline-&-Sync-Screen) |
| `sync_run` | run_id + Schritt | Protokoll der Sync-Läufe (Trigger, Schritt, Zeiten, Ergebnis) |

`query_key` ist eine kanonische Serialisierung des Filterzustands (inkl. Sortierung, mit sortierten
ID-Listen), sodass gleiche Abfragen denselben Schlüssel haben.

Migrationen sind versioniert und nur additiv; ein inkompatibler Schemawechsel darf den Cache
verwerfen (Nutzer bekommt einen Hinweis-Toast), **nicht** aber die Server-Konfiguration.

### 4.3 Lese-/Schreibregeln
- UI beobachtet die DB (reaktive Abfragen). Netzwerkantworten werden in die DB geschrieben; die UI
  aktualisiert sich daraus. Dadurch zeigen alle Listen sofort Änderungen (ein Dokument, das nicht
  mehr zum Filter passt, verschwindet; ein geändertes Sortierfeld verschiebt die Zeile).
- **Schreiboperationen gehen immer erst an den Server**; nur bei Erfolg wird der Cache
  aktualisiert. Scheitert nur das Cache-Update, gilt die Operation als erfolgreich und ein
  "Heal"-Lauf (Stammdaten-Sync bzw. Dokument-Abgleich) wird fällig.
- Dokumente werden immer **ganz** ersetzt; deshalb müssen gecachte Listenzeilen `permissions`
  enthalten (`full_perms=true`).
- Lösch-Markierung: Während eines Listenabrufs gelöschte Dokumente dürfen nicht wieder auftauchen
  (Lösch-Log mit Zeitmarke, die vor dem Abruf genommen wird).
- Offline werden Berechtigungen lokal geprüft (Owner/Permissions-Logik, siehe API-Doku §8).

---

## 5. Synchronisation

### 5.1 Phasen (immer in dieser Reihenfolge)
1. **elements** – UI-Settings (Benutzer + Rechte) holen, dann alle Stammdaten-Collections, nur
   die, für die der Benutzer `view`-Recht hat; einzelne 403 werden übersprungen.
2. **reconcile** – drei Teil-Sweeps:
   - **Löschabgleich**: `GET /api/documents/?fields=id&page_size=25000` (eindeutig nach `id`
     sortiert) → alle lokalen Dokumente, die fehlen, entfernen (Paperless hat keinen Lösch-Feed).
   - **Delta**: ab dem gespeicherten Wasserzeichen (neuestes angewandtes `modified`) aufsteigend
     nach `modified` paginieren (`modified__date__gt = Wasserzeichen − 1 Tag`), jede Seite
     anwenden und das Wasserzeichen pro Seite festschreiben (unterbrechbar/fortsetzbar). Ohne
     Wasserzeichen: Baseline aus dem neuesten gecachten `modified`.
   - **Mitgliedschaft**: für Saved Views / gecachte Listen die geordnete ID-Liste
     (`fields=id`, mit `ordering=<feld>,id`) holen und `query_order` neu schreiben.
   - Offline behaltene Views/Dokumente auffrischen.
3. **seed** – einmalig die Standardliste komplett durchpaginieren, damit jede Dokumentzeile
   existiert (beide Modi).
4. **fill** (nur *Gesamte Bibliothek*, nur bei günstiger Verbindung oder erlaubtem Mobilfunk) –
   jede Saved View + Standardliste vollständig paginieren; danach **Detail-Fill**
   (Notizen nur für Dokumente mit `notes_count > 0`, `/metadata/` je Version, begrenzte
   Parallelität) und **Content-Fill** (Volltexte in Batches über `id__in` +
   `fields=id,modified,versions,content`, neueste zuerst). Läuft höchstens 1×/24 h als Backstop.
5. **files** – Archiv-PDF jedes betroffenen Dokuments über die Hintergrund-Session
   herunterladen (Gesamte Bibliothek: alle; sonst: nur Offline behaltene).

### 5.2 Planung (`SyncPlan`, rein funktional)
- Eingaben: Server-Snapshots (Credential vorhanden/fehlend/nicht lesbar, Modus, Mobilfunk-Opt-in),
  letzter Sweep je Server, Jetzt, Drossel, Link-Kosten (unmetered / teuer / Low Data).
- Server ohne Credential → nur "needs auth" markieren, kein Netzwerk, keine Drossel.
- Keychain nicht lesbar (Gerät gesperrt) → Server diesmal auslassen.
- Gedrosselt → auslassen. Sonst Phasen `cheap` = {elements, reconcile} oder `full` =
  {elements, reconcile, fill, files}, letztere nur bei Gesamte Bibliothek und passender Verbindung.
- Reihenfolge: nie synchronisierte Server zuerst, dann ältester letzter Sweep.
- Neu hinzugefügte Server bekommen sofort einen ungedrosselten Erst-Sync.

### 5.3 Auslöser
- App-Start / Vordergrund, Serverwechsel, Pull-to-Refresh (erzwingt), Öffnen einer Liste
  (Eager-Fill dieser Abfrage: Seite 1 sofort, Rest im Hintergrund), Wiederherstellung der
  Verbindung (VPN), Hintergrundtasks.
- Wechsel in den Hintergrund: laufender Sync bekommt Background-Time zum sauberen Abschluss.

### 5.4 Hintergrund
- `BGAppRefreshTask` `com.paulgessinger.swift-paperless.sync.refresh` – leichter Sync aller Server.
- `BGProcessingTask` `com.paulgessinger.swift-paperless.sync.processing` – schwere Fills (nachts,
  ggf. mit Strom/WLAN).
- Hintergrund-`URLSession` (Identifier mit `….files`) für Bibliotheks-Downloads; Events auch nach
  App-Neustart verarbeiten.

### 5.5 Speicherverwaltung
- Budget Dokumentdateien **500 MB**, Thumbnails **200 MB**, Verdrängung nach
  `last_accessed_at` (LRU). Offline behaltene und (bei Gesamte Bibliothek) alle Bibliotheksdateien
  sind ausgenommen.
- Kürzlich benutzte Dateien (< 5 min) nie verdrängen. Zugriffs-Stempel max. 1×/min schreiben.
- Reparatur-Walk (≤ 1×/h): Dateien ohne Indexzeile, die älter als 1 h sind, löschen; Indexzeilen
  ohne Datei entfernen. Reihenfolge beim Speichern: **erst Datei, dann Indexzeile**.
- Ad-hoc-Abfragen (weder Standardliste noch Saved View): die 20 zuletzt genutzten bleiben, ältere
  werden samt nur von ihnen gehaltenen Dokumenten aufgeräumt. Lange, nicht angesehene Listen werden
  im Modus "Zuletzt angesehen" beim Start gekürzt.
- Pausieren, wenn freier Gerätespeicher unter eine Schwelle fällt.

### 5.6 Datei-Download-Regeln
- Cache-Treffer gilt, wenn Indexzeile `modified` ≥ Dokument-`modified` und Datei existiert.
- Sonst Download über `/preview/` mit `If-None-Match: "<gespeicherte Checksumme>"`; **304** →
  Datei behalten, nur neu datieren. ETag der Antwort (ohne `W/` und Quotes) = Checksumme.
- Gleichzeitige Downloads derselben (Datei, modified) teilen sich einen Request; alle Aufrufer
  bekommen Fortschritt.
- Ohne `modified` oder ohne Store: nur temporärer Download, kein Caching.

---

## 6. App-Lebenszyklus

1. Start: Settings laden, DB öffnen (Bootstrap-Screen bei Migrationen), ConnectionManager laden,
   aktiven Server aktivieren (Repository mit "known versions" sofort nutzbar), DocumentStore
   beobachtet DB, Sync anstoßen, Quick-Actions setzen, What's New prüfen.
2. Kein Server → Willkommen/Login.
3. Deep Links / Quick Actions / Shortcut-URLs werden in eine `Route` geparst und an den
   Router übergeben (ggf. erst Server wechseln).
4. Biometrische Sperre: beim Inaktivwerden verdecken; bei Rückkehr (nach Hintergrund) Face ID.
5. DB-Suspension: Wenn App oder Extension in den Hintergrund gehen, DB-Zugriffe suspendieren, damit
   iOS die App nicht wegen gehaltener SQLite-Locks in der App Group beendet.

---

## 7. Sicherheit & Datenschutz

- Tokens nur in der Keychain; nie loggen (maskieren).
- Eigene Header nur an den Paperless-Origin senden (bei OIDC nicht an den Identity-Provider).
- Keine Drittanbieter-Analytics. Externe Verbindungen außer dem Paperless-Server: GitHub
  (Release Notes), App Store (Tips), optional Telemetrie-Server.
- Self-signed Zertifikate nur über das iOS-Trust-Store (kein "Zertifikat ignorieren").
