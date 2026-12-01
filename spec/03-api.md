# 03 – Paperless-ngx REST-API (wie die App sie nutzt)

Offizielle Referenz: <https://docs.paperless-ngx.com/api/>. Dieses Dokument beschreibt genau die
Teilmenge, die die App verwendet, inklusive aller Eigenheiten, auf die man beim Nachbau stößt.
Login-Flows (Token holen, OIDC, TOTP) stehen in [05-integrationen.md](05-integrationen.md); die
Filter-Query-Parameter in [04-filter.md](04-filter.md).

---

## 1. Grundlagen

### 1.1 URLs
- `BASE` = vom Nutzer eingegebene Server-URL (Schema http/https, evtl. mit Unterpfad, ohne
  abschließenden `/`).
- API-Pfade: `BASE + /api/<ressource>/` – **immer mit abschließendem Slash**, dann Query-String.
- Web-UI-Link eines Dokuments: `BASE/documents/{id}/`. Öffentlicher Share-Link: `BASE/share/{slug}/`.
- Paginierte Antworten enthalten absolute `next`-URLs. Hinter Reverse-Proxies kommen diese oft mit
  falschem Schema (`http` statt `https`) zurück → **Schema der `next`-URL durch das Schema der
  Verbindung ersetzen**.

### 1.2 Standard-Header
```
Authorization: Token <api-token>              # wenn Token-Auth
Accept: application/json; version=<N>         # N = erkannte API-Version (3…10)
Content-Type: application/json                # bei JSON-Body
<benutzerdefinierte Header der Verbindung>
```
**Ohne Token** (Server mit `PAPERLESS_AUTO_LOGIN_USERNAME`, Proxy-Auth): Session-Cookie wird
verwendet. Django verlangt dann bei unsicheren Methoden CSRF: Cookie `csrftoken` aus dem
Cookie-Store lesen und senden als `X-CSRFToken: <wert>` plus `Referer: <scheme>://<host>[:port]/`.

### 1.3 Versionierung
- Jede Antwort enthält die Header `X-Version` (Backend, z. B. `2.14.3`) und `X-Api-Version`
  (z. B. `9`). Werden auch bei 401/403 gesetzt.
- **Probe**: `GET /api/ui_settings/` (Timeout 10 s, ohne Cache), Header lesen – auch wenn der Status
  nicht 200 ist.
- **Fallback**, wenn Header fehlen (Proxy entfernt sie): dieselbe URL mit
  `Accept: application/json; version=N` für N = 10, 9, …, 3 aufrufen; die erste Version, die
  **nicht mit 406** beantwortet wird, gilt. Backend-Version bleibt dann unbekannt → alle
  Feature-Gates konservativ "aus".
- Transportfehler bei der Probe = Server unerreichbar → mit Minimum (3) bzw. gespeicherter Version
  weiterarbeiten.
- Effektive Version = `min(10, erkannte ?? 3)`.
- **406 Not Acceptable** auf irgendeiner Anfrage ⇒ Version unpassend: neu proben, Request einmal mit
  neuer Version wiederholen; wurde der Request mit einer inzwischen veralteten Version gesendet,
  direkt mit der aktuellen wiederholen.
- Unterstützt: Backend ≥ **1.14.1**, API 3…10.

### 1.4 Feature-Gates (Backend-Version / API-Version)

| Feature | Bedingung | Wirkung |
|---|---|---|
| `nextAsnEndpoint` | Backend ≥ 2.0.0 | `/api/documents/next_asn/` verfügbar |
| `documentIDFilter` | Backend ≥ 2.0.0 | `id__in`-Filter (ältere ignorieren ihn und liefern **alles**!) |
| `taskAcknowledgeEndpoint` | ≥ 2.14.0 | `/api/tasks/acknowledge/` statt `/api/acknowledge_tasks/` |
| `customFieldsOnCreate` | ≥ 2.19.0 | `custom_fields` beim Upload |
| `dateFilterPreviousIntervals`, `dateFilterModified` | ≥ 2.20.0 | Datumsbereiche "vorige Woche/…", Filter auf `modified` |
| `savedViewNewVisibility`, `savedViewPermissions` | API ≥ 10 oder Backend ≥ 3.0 | Sichtbarkeit von Saved Views über UI-Settings; Owner/Permissions an Saved Views |
| `taskListEnvelope` | API ≥ 10 oder ≥ 3.0 | Tasks als paginierte Liste mit neuem Schema (v10) |
| `tantivySimpleSearch` | API ≥ 10 oder ≥ 3.0 | Suche über `text` / `title_search` statt `title_content` / `title__icontains` |
| `hasDuplicatesFilter` | ≥ 3.2.0 | `has_duplicates`-Filter |
| `appConfigViewPermission` | ≥ 3.5.0 | `/api/config/` braucht `view_applicationconfiguration` |

Wichtig: Unbekannte Query-Parameter werden vom Server **still ignoriert** → ein nicht gegateter
Filter liefert die ungefilterte Liste. Deshalb strikt gaten.

### 1.5 Statuscodes und Erwartungen

| Operation | erwarteter Status |
|---|---|
| GET, PATCH, sonstige POST | 200 |
| POST (Anlegen eines Objekts) | 201 |
| DELETE | 204 |

Abweichungen:
- `401` → Token ungültig/abgelaufen (≠ falsche Zugangsdaten beim Login).
- `403` → fehlende Berechtigung (Body: `{"detail": "..."}`).
- `404` bei Einzelabruf → Objekt existiert nicht (wird als "nicht gefunden" behandelt, kein Fehler).
- `406` → API-Version nicht akzeptiert.
- `413` beim Upload → Datei zu groß.
- `400` → Validierungsfehler; Body ist ein Objekt `{feld: [meldungen]}` bzw.
  `{"non_field_errors": [...]}` bzw. `{"detail": "..."}`.

### 1.6 Listen-Antwort (Paging)
```json
{ "count": 1234, "next": "https://host/api/documents/?page=2&...", "previous": null,
  "results": [ ... ] }
```
- Stammdaten werden mit `page_size=100000` in (meist) einer Seite geholt, trotzdem `next` folgen.
- Dokumente: `page_size=250` (Standard der App).
- Ausnahmen ohne Envelope: `/api/documents/{id}/notes/`, `/api/documents/{id}/share_links/`,
  `/api/config/` (Array), Tasks bei API < 10 (Array).

### 1.7 Datums-/Zeitformate
- Zeitstempel: ISO-8601 mit oder ohne Sekundenbruchteile (`2024-05-01T12:34:56.123456+02:00`).
  Decoder akzeptiert beides sowie reines `YYYY-MM-DD` (lokale Zeitzone).
- `created` eines Dokuments: **nur Datum** behandeln. Lesen: die ersten 10 Zeichen `YYYY-MM-DD`
  (auch wenn der Server einen Zeitstempel liefert), als lokale Mitternacht interpretieren. Schreiben:
  `"YYYY-MM-DD"`.
- Encoder für Requests: ISO-8601.
- Datumswerte in Filterregeln/Query-Parametern: `YYYY-MM-DD` (UTC).

### 1.8 Gemeinsame Typen

**Owner**: `null` = niemand, Zahl = Benutzer-ID. Clientseitig zusätzlich "unset" (nicht
mitsenden), damit der Server seinen Default anwendet.

**Permissions** (Lesen mit `full_perms=true`):
```json
{ "view":   { "users": [1, 2], "groups": [3] },
  "change": { "users": [1],    "groups": [] } }
```
Schreiben über das Feld **`set_permissions`** (gleiche Form).

**Matching**: `matching_algorithm` Integer: 0 none, 1 any, 2 all, 3 literal, 4 regex, 5 fuzzy,
6 auto; dazu `match` (String) und `is_insensitive` (Bool).

**Farbe**: `"#rrggbb"` (genau 6 Hex-Ziffern).

---

## 2. Endpunkt-Übersicht

| Methode | Pfad | Zweck |
|---|---|---|
| GET | `/api/` | (Erreichbarkeit) |
| POST/GET | `/api/token/` | Token holen / Login-Probe (siehe 05) |
| GET, POST | `/api/ui_settings/` | Aktueller Benutzer, Rechte, UI-Einstellungen; Versionsprobe |
| GET | `/api/documents/` | Dokumentliste (Filter, Paging, Sortierung, Feld-Projektion) |
| GET, PATCH, DELETE | `/api/documents/{id}/` | Einzeldokument |
| POST | `/api/documents/post_document/` | Upload (multipart) |
| GET | `/api/documents/{id}/thumb/` | Thumbnail (WebP/PNG) |
| GET | `/api/documents/{id}/download/` | Datei herunterladen |
| GET | `/api/documents/{id}/preview/` | wie download, aber mit ETag/`If-None-Match` → 304 |
| GET | `/api/documents/{id}/metadata/` | Datei-Metadaten |
| GET | `/api/documents/{id}/suggestions/` | Klassifizierungsvorschläge |
| GET, POST, DELETE | `/api/documents/{id}/notes/` | Notizen |
| GET | `/api/documents/{id}/share_links/` | Share-Links eines Dokuments |
| GET | `/api/documents/next_asn/` | nächste freie ASN (≥ 2.0) |
| POST | `/api/share_links/` | Share-Link anlegen |
| DELETE | `/api/share_links/{id}/` | Share-Link löschen |
| GET/POST | `/api/tags/`, GET/PATCH/DELETE `/api/tags/{id}/` | Tags |
| … | `/api/correspondents/…` | Korrespondenten |
| … | `/api/document_types/…` | Dokumenttypen |
| … | `/api/storage_paths/…` | Speicherpfade |
| … | `/api/saved_views/…` | Saved Views |
| GET | `/api/custom_fields/` | Custom Fields (nur lesen) |
| GET | `/api/users/`, `/api/groups/` | Benutzer, Gruppen |
| GET | `/api/tasks/`, `/api/tasks/{id}/` | Server-Tasks |
| POST | `/api/tasks/acknowledge/` bzw. `/api/acknowledge_tasks/` | Tasks quittieren |
| GET, POST | `/api/trash/` | Papierkorb |
| GET | `/api/config/` | Server-Konfiguration (ASN-Barcode-Präfix) |
| GET | `/api/remote_version/` | Neueste Paperless-Version / Update verfügbar |
| – | `/api/auth/headless/…`, `/accounts/login/` | OIDC (siehe 05) |

(`/api/search/autocomplete/?term=&limit=` existiert als Option, wird aber nicht aktiv genutzt.
`bulk_edit` wird nicht verwendet; Massenaktionen gibt es nur im Papierkorb.)

---

## 3. Dokumente

### 3.1 Liste: `GET /api/documents/`
Query-Parameter:

| Parameter | Wert | Hinweis |
|---|---|---|
| `page` | 1… | |
| `page_size` | 250 (Listen), 25000 (ID-Sweeps), N (id__in) | |
| `truncate_content` | `true` | Volltext gekürzt – nie aus Listen als Volltext speichern |
| `full_perms` | `true` | liefert `permissions` (und dafür **kein** `user_can_change`) |
| `fields` | z. B. `id` oder `id,modified,versions,content` | Feld-Projektion; dann **kein** `full_perms` |
| `ordering` | `[-]<sortfeld>[,id]` | `-` = absteigend; `,id` als Tiebreaker für stabiles Paging |
| `id__in` | `1,2,3` | nur mit Gate `documentIDFilter` |
| Filter | siehe [04-filter.md](04-filter.md) | |

**Stabiles Paging**: Alle UI-Sortierfelder sind nicht eindeutig; Offset-Paging kann Zeilen
doppelt/fehlend liefern. Wer alle Seiten holt und die Reihenfolge behält: `ordering=<feld>,id`.
Wer nur die ID-Menge braucht: `ordering=id`.

Dokument-Objekt (Antwort):
```json
{
  "id": 42,
  "title": "Rechnung März",
  "archive_serial_number": 1001,
  "document_type": 3,
  "correspondent": 7,
  "created": "2024-03-01",                 // ggf. auch Zeitstempel → nur Datum verwenden
  "tags": [1, 5],
  "added": "2024-03-02T10:11:12.345+01:00",
  "modified": "2024-03-05T08:00:00+01:00",
  "original_file_name": "scan.pdf",
  "archived_file_name": "2024-03-01 Rechnung März.pdf",   // null = kein Archiv-PDF
  "mime_type": "application/pdf",
  "storage_path": null,
  "owner": 2,
  "page_count": 3,
  "notes": [ ... ],                         // siehe 3.6, Form versionsabhängig
  "custom_fields": [ {"field": 4, "value": "EUR12.50"}, {"field": 9, "value": [12, 13]} ],
  "versions": [ {"id": 42, "added": "...", "version_label": null, "checksum": "abc…", "is_root": true} ],
  "duplicate_documents": [ {"id": 77, "title": "…", "deleted_at": null} ],
  "permissions": { "view": {...}, "change": {...} },   // nur mit full_perms
  "user_can_change": true,                              // nur ohne full_perms
  "content": "OCR-Text …"
}
```
Felder `versions`, `duplicate_documents`, `page_count`, `notes` sind versionsabhängig optional.

**Versionen**: aktuelle Version = höchste `versions[].id`, sonst die Dokument-ID. Den Parameter
`?version=` nur senden, wenn der Server überhaupt `versions` liefert.

**Custom-Field-Werte** (`value`): String, Integer, Float, Bool, Integer-Array (documentlink) oder
`null`. Typ ergibt sich aus der Felddefinition. Unbekannte Wertformen nicht verwerfen, sondern als
"unbekannt" markieren und beim Speichern einen Fehler melden statt Daten zu verlieren.

### 3.2 Einzeldokument
- `GET /api/documents/{id}/?full_perms=true` – enthält den **vollen** `content` (→ als Volltext
  speichern). 404 → existiert nicht/kein Zugriff.
- `GET /api/documents/?page=1&page_size=N&truncate_content=true&full_perms=true&id__in=…` –
  mehrere auf einmal (Gate), sonst einzeln.
- ASN-Suche: `GET /api/documents/?page=1&archive_serial_number=1001&…` → erstes Ergebnis.

### 3.3 Ändern: `PATCH /api/documents/{id}/?full_perms=true`
Body (immer vollständig, `null` explizit senden):
```json
{
  "id": 42,
  "title": "Rechnung März",
  "archive_serial_number": null,
  "document_type": 3,
  "correspondent": null,
  "created": "2024-03-01",
  "tags": [1, 5],
  "storage_path": null,
  "owner": 2,                         // oder null
  "page_count": 3,
  "custom_fields": [ {"field": 4, "value": "EUR12.50"} ],
  "set_permissions": { "view": {"users": [], "groups": []}, "change": {"users": [], "groups": []} }
}
```
`set_permissions` nur senden, wenn Permissions bekannt sind. Antwort = aktualisiertes Dokument
(mit `full_perms` angefordert, damit der Cache vollständig bleibt).
"Inbox-Tags entfernen" = PATCH mit `tags` ohne alle Tags, deren `is_inbox_tag` true ist.

### 3.4 Löschen: `DELETE /api/documents/{id}/` → 204 (landet im Papierkorb).

### 3.5 Upload: `POST /api/documents/post_document/`
`multipart/form-data`, Text-Parts mit `Content-Type: text/plain`:

| Part | Wert |
|---|---|
| `title` | nur wenn nicht leer (sonst leitet der Server ihn vom Dateinamen ab) |
| `correspondent`, `document_type`, `storage_path` | ID |
| `created` | `YYYY-MM-DD` |
| `archive_serial_number` | Zahl |
| `tags` | **einmal pro Tag** wiederholt |
| `custom_fields` | (≥ 2.19) JSON-Objekt als String: `{"4": "EUR12.50", "9": [12], "11": null}` (Feld-ID → Wert, keine doppelten IDs) |
| `document` | Datei, `filename="…"`, `Content-Type` aus Dateiendung |

Antwort 200 mit Task-UUID (String). 413 → "zu groß". Danach Task verfolgen (§9).

### 3.6 Notizen
- `GET /api/documents/{id}/notes/` → Array:
  ```json
  [ {"id": 5, "note": "Text", "created": "…", "user": {"id": 2, "username": "anna"}} ]
  ```
  `user` kann je nach API-Version auch nur eine Zahl (Benutzer-ID) oder `null` sein.
- `POST /api/documents/{id}/notes/` Body `{"note": "Text"}` → **komplette** neue Notizliste.
- `DELETE /api/documents/{id}/notes/?id={noteId}` → komplette neue Notizliste (Status 200).
- Im Dokument-Objekt ist `notes` je nach Version: Array von Notiz-Objekten (≥ 2.15, dann
  offline-fähig direkt aus der Liste), Array von Zahlen (nur IDs → nur Anzahl verwenden) oder
  Array roher Zeilen mit Feld `document` (→ nur Anzahl verwenden).

### 3.7 Dateien
- Thumbnail: `GET /api/documents/{id}/thumb/[?version=V]` – Bilddaten, HTTP-Cache erlaubt.
  Gleiche Auth-Header (wichtig für Bild-Lader).
- Download: `GET /api/documents/{id}/download/[?original=true][&version=V]`.
- Preview: `GET /api/documents/{id}/preview/[?original=true][&version=V]` – liefert dieselbe Datei,
  aber mit `ETag` = Checksumme und Unterstützung für `If-None-Match: "<checksumme>"` → `304`.
  Ohne Archivversion (`archived_file_name == null`) liefert der Server für "Archiv" das Original
  ohne ETag → dann direkt `original=true` anfordern.
- Volltexte gesammelt: `GET /api/documents/?page=1&page_size=N&fields=id,modified,versions,content&id__in=…`.

### 3.8 Metadaten: `GET /api/documents/{id}/metadata/`
```json
{ "original_checksum": "…", "original_size": 12345, "original_mime_type": "application/pdf",
  "media_filename": "…", "has_archive_version": true,
  "original_metadata": [ {"namespace": "…", "prefix": "…", "key": "…", "value": "…"} ],
  "archive_checksum": "…", "archive_media_filename": "…", "original_filename": "scan.pdf",
  "archive_size": 23456, "archive_metadata": [ … ], "lang": "de" }
```

### 3.9 Vorschläge: `GET /api/documents/{id}/suggestions/`
```json
{ "correspondents": [7], "tags": [1, 5], "document_types": [3], "storage_paths": [], "dates": ["2024-03-01"] }
```
Alle Felder optional.

### 3.10 Nächste ASN
- ≥ 2.0: `GET /api/documents/next_asn/` → nackte Zahl, z. B. `1002`.
- Älter: `GET /api/documents/?page=1&page_size=1&ordering=-archive_serial_number` → erste ASN + 1
  (oder 1).

### 3.11 Share-Links
- `GET /api/documents/{id}/share_links/` → Array
  `{"id", "created", "expiration" (null=nie), "slug", "document", "file_version": "original"|"archive"}`.
- `POST /api/share_links/` Body `{"document": 42, "expiration": "<ISO8601>"|null, "file_version": "archive"}` → 201.
- `DELETE /api/share_links/{id}/` → 204.
- Öffentliche URL: `BASE/share/{slug}/`.

### 3.12 Papierkorb
- `GET /api/trash/?page=1&page_size=100000` → Liste von Dokument-Objekten.
- `POST /api/trash/` Body `{"action": "restore"|"empty", "documents": [ids]}` → 200.

---

## 4. Stammdaten

Alle Collections: `GET /api/<res>/?page_size=100000` (Paging trotzdem folgen),
`GET/PATCH/DELETE /api/<res>/{id}/`, `POST /api/<res>/` (201).
Beim **Anlegen** zusätzlich optional `owner` (weglassen = Server-Default) und `set_permissions`.
Beim **Ändern** sendet die App nur die unten genannten Felder (keine Permissions).

### 4.1 Tags `/api/tags/`
Lesen:
```json
{ "id": 1, "name": "Inbox", "slug": "inbox", "color": "#a6cee3", "is_inbox_tag": true,
  "match": "", "matching_algorithm": 6, "is_insensitive": true,
  "parent": null, "children": [ { …Tag… } ], "document_count": 12 }
```
Verschachtelte Tags: Antworten können Kinder zusätzlich unter `children` enthalten →
**rekursiv flach machen und nach ID deduplizieren**. Hierarchie über `parent`.
Anlegen: `is_inbox_tag, name, slug, color, match, matching_algorithm, is_insensitive, owner?, set_permissions?, parent?`.
Ändern (PATCH): `id, is_inbox_tag, name, slug, color, match, matching_algorithm, is_insensitive, parent` (`parent` explizit `null` zum Lösen).

### 4.2 Korrespondenten `/api/correspondents/`
Lesen: `id, name, slug, match, matching_algorithm, is_insensitive, document_count?, last_correspondence?`.
Anlegen: `name, matching_algorithm, match, is_insensitive, owner?, set_permissions?`.
Ändern: `id, name, matching_algorithm, match, is_insensitive`.

### 4.3 Dokumenttypen `/api/document_types/`
Wie Korrespondenten (ohne `last_correspondence`).

### 4.4 Speicherpfade `/api/storage_paths/`
Zusätzlich Feld `path` (Template) beim Lesen, Anlegen und Ändern.

### 4.5 Custom Fields `/api/custom_fields/` (nur lesen)
```json
{ "id": 4, "name": "Betrag", "data_type": "monetary",
  "extra_data": { "select_options": [ {"id": "abc", "label": "Rot"} ], "default_currency": "EUR" },
  "document_count": 3 }
```
`data_type` ∈ `string, longtext, url, date, boolean, integer, float, monetary, documentlink, select`;
unbekannte Typen tolerieren. `select_options` kann `null`-Einträge enthalten → ignorieren.

### 4.6 Saved Views `/api/saved_views/`
```json
{ "id": 3, "name": "Inbox", "show_on_dashboard": true, "show_in_sidebar": true,
  "sort_field": "created", "sort_reverse": true,
  "filter_rules": [ {"rule_type": 6, "value": "1"} ],
  "owner": 2, "permissions": {…}, "user_can_change": true }
```
- `sort_field` kann `null` oder unbekannt sein → tolerieren. `show_*` können fehlen (API ≥ 10:
  Sichtbarkeit steht in den UI-Settings, siehe §5).
- Anlegen: `name, show_on_dashboard, show_in_sidebar, sort_field, sort_reverse, filter_rules, owner?, set_permissions?`.
- Ändern: `id, name, show_on_dashboard, show_in_sidebar, sort_field, sort_reverse, filter_rules, owner, set_permissions?`.
- Filterregeln: siehe [04-filter.md](04-filter.md).

### 4.7 Benutzer & Gruppen
- `GET /api/users/?page_size=100000` → `{id, username, is_superuser, groups: [ids]}` (weitere Felder ignorieren).
- `GET /api/groups/?page_size=100000` → `{id, name}`.
- Beide können 403 liefern (dann ohne Namen arbeiten).

---

## 5. UI-Settings / aktueller Benutzer: `/api/ui_settings/`

`GET`:
```json
{
  "user": { "id": 2, "username": "anna", "is_superuser": false, "groups": [1] },
  "settings": {
    "app_title": "Mein Archiv",
    "document_editing": { "remove_inbox_tags": false },
    "permissions": { "default_owner": 2, "default_view_users": [], "default_view_groups": [],
                     "default_edit_users": [], "default_edit_groups": [] },
    "saved_views": { "dashboard_views_visible_ids": [3], "sidebar_views_visible_ids": [3, 4] },
    "…": "weitere Web-UI-Einstellungen"
  },
  "permissions": [ "view_document", "add_document", "change_tag", "…" ]
}
```
- `permissions` = Liste `"<op>_<resource>"`, `op` ∈ `view, add, change, delete`, `resource` ∈
  `document, tag, correspondent, documenttype, storagepath, savedview, paperlesstask, uisettings,
  note, mailaccount, mailrule, user, group, sharelink, customfield, workflow,
  applicationconfiguration`. Unbekannte ignorieren.
- `default_owner` fehlt ⇒ "unset" (nicht dasselbe wie `null`).
- **Ändern**: `POST /api/ui_settings/` mit Body `{"settings": {...}}`. Der Server ersetzt das
  gesamte Settings-Objekt → **vorher GET, eigene Werte rekursiv in das bestehende
  `settings`-Objekt mergen, dann POST**, sonst gehen Web-UI-Einstellungen verloren.
- Mindestberechtigung für die App: `view_uisettings`.

---

## 6. Server-Konfiguration & Version
- `GET /api/config/` → Array; erstes Element `{"id": 1, "barcode_asn_prefix": "ASN", …}`.
  Ab 3.5 nur mit `view_applicationconfiguration`; 403 tolerieren (dann ohne Präfix).
- `GET /api/remote_version/` → `{"version": "v2.14.7", "update_available": false}` (führendes `v`
  entfernen).

---

## 7. Fehler- und Berechtigungsverhalten
- Stammdaten nur laden, wenn `view_<resource>` vorhanden ist; 403 einer einzelnen Ressource
  überspringen statt den ganzen Sync abzubrechen.
- UI-Aktionen nach Rechtematrix (add/change/delete) ein-/ausblenden.
- Beim Start ohne geladene Rechte (offline): so tun, als seien Rechte vorhanden (letzte bekannte
  Matrix aus dem Cache), nicht "keine Berechtigung" anzeigen.

## 8. Objekt-Berechtigungen (clientseitige Prüfung)
Für Dokumente, Saved Views usw. mit `owner`/`permissions`:
- **canChange**: Superuser; oder Owner ist `null`/unset/ich; oder ich in `change.users`; oder
  eine meiner Gruppen in `change.groups`.
- **canView**: canChange; oder ich in `view.users`; oder Gruppe in `view.groups`.
- **canDelete**: Superuser oder Owner ist `null`/unset/ich.
- Zusätzlich global: `change_document` usw. aus der Rechtematrix.

---

## 9. Tasks

### 9.1 Liste
`GET /api/tasks/?task_name=consume_file&task_type=consume_file&acknowledged=false&page_size=N`
(beide Parameternamen senden: ältere Server lesen `task_name`, neuere `task_type`).

**API < 10** – Antwort ist ein **nacktes Array**, nicht paginiert:
```json
[ { "id": 10, "task_id": "uuid", "task_file_name": "scan.pdf", "task_name": "consume_file",
    "date_created": "…", "date_done": "…", "type": "file", "status": "SUCCESS",
    "result": "Success. New document id 42 created", "acknowledged": false,
    "related_document": "42" } ]
```
Duplikat-Fehler aus `result` per Regex erkennen:
`^(.*): Not consuming (.*): It is a duplicate of (.*) \(#(\d+)\)\.?$` → Gruppe 4 = ID des
vorhandenen Dokuments.

**API ≥ 10** – paginierte Liste (`ListResponse`):
```json
{ "id": 10, "task_id": "uuid", "task_type": "consume_file", "trigger_source": "…",
  "status": "success", "date_created": "…", "date_done": "…",
  "input_data": { "filename": "scan.pdf" },
  "result_data": { "document_id": 42, "reason": "…", "duplicate_of": 7, "error_message": "…" },
  "related_document_ids": [42], "acknowledged": false }
```
`status` case-insensitiv auf `PENDING, STARTED, SUCCESS, FAILURE, RETRY, REVOKED` mappen
(sonst UNKNOWN). `result_data`-Felder einzeln tolerant dekodieren (falsche Typen → ignorieren).
Aktiv = PENDING/STARTED/RETRY.

### 9.2 Einzeln: `GET /api/tasks/{id}/` (Form je nach Version), 404 → nil.

### 9.3 Quittieren
`POST /api/tasks/acknowledge/` (≥ 2.14) bzw. `POST /api/acknowledge_tasks/` mit
`{"tasks": [10, 11]}`.

---

## 10. Robustheitsregeln (aus der Praxis)
- **Nie** bei unbekannten Enum-Werten oder Zusatzfeldern scheitern; unbekanntes Sortierfeld,
  unbekannter Custom-Field-Typ, unbekannter Regeltyp → als "other" durchreichen.
- Filterregel-Werte können als Zahl oder als String kommen (`"1"` vs. `1`) – beides akzeptieren.
- Bei Decodierfehlern den Ressourcentyp und Pfad im Fehler mitgeben (Diagnose).
- Große Antworten im Hintergrund dekodieren.
- 400 auf `/api/` kann auf mTLS-Probleme hindeuten; 403 auf `/api/token/` kann bedeuten, dass
  Auto-Login aktiv ist (dann keine Credentials POSTen, CSRF-Fehler).
