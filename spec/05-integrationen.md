# 05 – Login, Deep Links, Erweiterungen, Scanner, Telemetrie

---

## 1. Login und Authentifizierung

### 1.1 Verbindungsparameter
- URL (Schema + Host[:Port][/Pfad]), eigene Header (Liste Key/Value), optionale mTLS-Identität
  (Name einer in der Keychain abgelegten PKCS#12-Identität).
- Alle Login-Requests verwenden dieselben Header und das Client-Zertifikat.

### 1.2 Server-Prüfung vor dem Login
`GET BASE/api/token/` (Timeout 15 s) nacheinander mit
`Accept: application/json; version=N` für N = 10, 9, …, 3:
- **405 Method Not Allowed** ⇒ Server erreichbar, Version N akzeptiert → gültig. Danach
  OIDC-Provider abfragen (§1.6).
- **406** ⇒ nächstkleinere Version probieren. Alle 406 → "Server zu alt / Version nicht
  unterstützt".
- Anderer Status ⇒ Fehler mit `detail`/`non_field_errors` aus dem Body anzeigen.
- Transportfehler ⇒ klassifizieren (Zertifikat, Offline, DNS, Timeout, Local Network denied –
  auf iOS < 26 erkennbar am zugrundeliegenden Fehler mit NWPath-Reason 29).

### 1.3 Benutzername + Passwort (+ TOTP)
```
POST BASE/api/token/
Content-Type: application/json
{"username": "anna", "password": "geheim", "code": "123456"}   // "code" nur nach MFA-Aufforderung
```
- Ohne Cookies senden (`httpShouldSetCookies = false`), sonst CSRF-Probleme bei Auto-Login-Servern.
- `200` → `{"token": "…"}`.
- `400` mit `{"non_field_errors": ["MFA code is required"]}` → TOTP-Feld einblenden, erneut senden.
- `400` sonst → "Ungültige Anmeldedaten" + Details.
- Andere Codes → Fehler mit Details.

### 1.4 API-Token
Token direkt übernehmen.

### 1.5 Ohne Anmeldung
Kein Token; Requests laufen über Session-Cookies / Proxy / mTLS; CSRF-Regel aus
[03-api.md §1.2](03-api.md#12-standard-header) beachten.

### 1.6 OIDC (Paperless ≥ 3.0, django-allauth "headless")
Redirect-URI der App: **`x-paperless://oidc-callback`** (muss beim IdP registriert sein; Public
Client mit PKCE, ohne Client-Secret).

Ablauf (eine URLSession mit gemeinsamem Cookie-Store, Header nur an den Paperless-Origin):
1. **Provider abfragen**: `GET BASE/api/auth/headless/app/v1/config` →
   `data.socialaccount.providers[]` mit `{id, name, flows: [...], client_id, openid_configuration_url}`.
   Nur Provider anzeigen, deren `flows` `provider_redirect` **und** `provider_token` enthalten und die
   eine `openid_configuration_url` haben. Icon = Favicon des IdP-Hosts. Decodierfehler ⇒ kein OIDC.
2. **CSRF holen**: `GET BASE/accounts/login/` → Cookie `csrftoken`.
3. **Scope ermitteln**: `POST BASE/api/auth/headless/browser/v1/auth/provider/redirect`
   (`application/x-www-form-urlencoded`, Header `X-CSRFToken`, `Referer: BASE`), Body
   `provider=<id>&callback_url=<BASE>&process=login&csrfmiddlewaretoken=<csrf>`, **Redirects nicht
   folgen**; `scope` aus dem Query-String des `Location`-Headers lesen.
4. **Discovery**: `GET <openid_configuration_url>` → `authorization_endpoint`, `token_endpoint`.
5. **PKCE**: zufälliger Verifier, Challenge = Base64URL(SHA-256(verifier)), Methode `S256`;
   `state` = zufällige UUID.
6. **Autorisierung** im System-Web-Auth-Sheet (`ASWebAuthenticationSession`, Callback-Schema
   `x-paperless`): `authorization_endpoint?client_id=…&redirect_uri=x-paperless://oidc-callback&response_type=code&scope=…&state=…&code_challenge=…&code_challenge_method=S256`.
   Abbruch durch Nutzer ⇒ still zurück. `state` prüfen, `code` lesen.
7. **Code-Tausch** beim IdP: `POST token_endpoint` (form-urlencoded)
   `grant_type=authorization_code&client_id=…&code=…&redirect_uri=…&code_verifier=…` →
   `{"id_token": "…"}`. Fehler: OAuth2-`error`/`error_description` anzeigen.
8. **Paperless-Token**: `POST BASE/api/auth/headless/app/v1/auth/provider/token`, JSON,
   Header `X-CSRFToken` + `Referer`:
   ```json
   {"provider": "<id>", "process": "login",
    "token": {"client_id": "<client_id>", "id_token": "<id_token>"},
    "csrfmiddlewaretoken": "<csrf>"}
   ```
   - 2xx → `meta.access_token` ist der API-Token.
   - **401** mit `data.flows[]` enthält `{id: "mfa_authenticate", is_pending: true}` und
     `meta.session_token` → TOTP nötig.
9. **TOTP bei OIDC**: `POST BASE/api/auth/headless/app/v1/auth/2fa/authenticate`, Header
   `x-session-token: <session_token>`, Body `{"code": "123456"}` →
   200: `meta.access_token`; 400 mit `errors[].code == "incorrect_code"` → falscher Code;
   401 → Sitzung abgelaufen (Flow neu starten).

### 1.7 Nach erfolgreicher Anmeldung
1. Repository mit Token bauen, `GET /api/ui_settings/` → Benutzer. 403 → "fehlende
   Berechtigung (UI Settings)", 401 → "Token ungültig".
2. `settings.app_title` (getrimmt, nicht leer) als Anzeigename.
3. Token in Keychain (Service/Account pro Server), Verbindung speichern inkl. erkannter Versionen
   und Auth-Methode (`password`, `token`, `sso`, `none`).

### 1.8 mTLS-Identitäten
- Import einer `.p12`-Datei mit Passwort (`SecPKCS12Import`), Ablage als Keychain-Identität unter
  frei wählbarem Namen. Hinweis an Nutzer: mit `openssl pkcs12 -export -legacy` erstellen,
  Zertifikate ≤ 365 Tage, Server-Zertifikat muss im iOS-Trust-Store sein (eigene CA).
- Bei `NSURLAuthenticationMethodClientCertificate`-Challenge: Credential aus Identität **plus
  Leaf-Zertifikat** liefern; andere Challenges Standardbehandlung.

---

## 2. Deep Links (`x-paperless://`)

Format: `x-paperless://v1/<resource>[/<pfad>][?params]`. Nur `v1` ist gültig. Optional überall
`server=<host[:port]>` bzw. `server=<user>@<host[:port]>` (URL-kodiert, ohne Schema): exakte
Übereinstimmung mit einer gespeicherten Verbindung → vorher dorthin wechseln; sonst aktiver Server.

| Resource | Beispiel | Wirkung |
|---|---|---|
| `document/<id>` | `x-paperless://v1/document/123?edit=tags` | Dokument öffnen; `edit` = `true/1/yes` (volles Edit-Sheet, Legacy) oder Feldname `title`, `tags`, `asn`, `correspondent`, `documentType`, `date`, `storagePath`, `owner`, `customFields`, `notes` (case-sensitiv). `false/0/no` oder fehlend auf bereits offenem Dokument schließt ein offenes Edit-Sheet. |
| `scan` | `x-paperless://v1/scan` | Kamera-Scanner öffnen |
| `clear_filter` | | alle Filter zurücksetzen |
| `open_filter/<setting>` | `…/open_filter/tags` | Filter-Sheet öffnen: `tags`, `correspondent`, `documentType`, `storagePath`, `asn`, `date`, `customField` |
| `close_filter` | | alle Filter-Sheets schließen |
| `set_filter` | `…/set_filter?tags=1,2,!3&tag_mode=all` | Filter setzen (s. u.) |

`set_filter`-Parameter (weggelassen oder leer = unverändert lassen):
- `tags`: `any` (zurücksetzen), `none` (keine Tags), `1,2,3`, mit `!id` = ausschließen (nur bei
  `tag_mode=all`); `tag_mode`: `any` (Default, ODER) | `all` (UND).
- `correspondent`, `document_type`, `storage_path`, `owner`: `any`, `none`, `1,2`, `!1,!2`
  (nur ausschließen); Mischen von Ein- und Ausschluss ist ungültig.
- `search` + `search_mode` (`title`, `content`, `title_content`, `advanced`).
- `asn` (`any`, `null`, `not_null`, Zahl) – hat Vorrang vor `asn_gt` / `asn_lt`.
- `date_created`, `date_added`, `date_modified`: `any`, `within_1w`, `within_1m`, `within_3m`,
  `within_1y`; oder `date_<x>_from` / `date_<x>_to` = `YYYY-MM-DD`.
- `sort_field`: API-Rohwert (`created`, `correspondent__name`, `custom_field_12`, …) oder Alias
  `asn`, `correspondent`, `document_type`, `storage_path`; `sort_order`: `asc`, `ascending`,
  `desc`, `descending`.

Fehler (Titel "Invalid Deep Link" + konkrete Meldung + Doku-Link): ungültiges Format, nicht
unterstützte Version, unbekannte Resource, fehlende/nicht-numerische Dokument-ID, ungültiges
`edit`, ungültiger `tag_mode`, ausgeschlossene Tags im `any`-Modus, ungültiger `search_mode`,
ungültige ASN, ungültiges Datum, ungültige Sortierung, gemischte Ein-/Ausschluss-IDs.

Die App erzeugt selbst Deep Links (Dokument teilen) und nutzt sie intern (Quick Action,
Shortcut-URLs).

---

## 3. Share-Extension

- Akzeptiert PDFs, Bilder und beliebige Dateien aus dem iOS-Share-Sheet (mehrere auf einmal).
- Anhänge werden in temporäre Dateien materialisiert; ungültige Anhänge → Fehlerseite mit
  Log-Export-Button.
- Nutzt denselben Verbindungs- und Datenbank-Stack (App Group, Keychain-Access-Group), aktiviert
  den aktiven Server, synchronisiert Stammdaten kurz, zeigt dann das **Upload-Formular**
  (identisch zur App, inkl. Serverauswahl, Standard-Upload-Tags).
- Mehrere Dateien: nacheinander, Titel "Dokument hinzufügen (2 / 5)"; nach der letzten schließt
  die Extension.
- Nicht angemeldet → Hinweis "In der App anmelden". 401 → "Login abgelaufen, in der App neu
  anmelden".
- Muss mit wenig Speicher auskommen; DB-Zugriffe beim Suspendieren freigeben.

---

## 4. Shortcuts / App Intents

**Aktion "Upload Document"** (läuft ohne App-Öffnen):
| Parameter | Typ | Pflicht |
|---|---|---|
| Dokument | Datei (`public.data`), kann vom vorherigen Schritt kommen | ja |
| Server | Entity "Paperless-Server" (Titel = Anzeigename/Host, Untertitel = Benutzer) | ja |
| Titel | String (leer ⇒ Server leitet vom Dateinamen ab) | nein |
| Dokumenttyp | Entity (Suche nach Name auf dem gewählten Server) | nein |
| Korrespondent | Entity | nein |
| Tags | Liste von Entities | nein |

- Zusammenfassung: "Upload ‹Dokument› to ‹Server›".
- Siri-Phrasen: "Upload document to ‹App›", "Upload a document to ‹App›".
- Entities werden per String-Query aus dem Cache/Server des gewählten Servers geladen.
- Ergebnis: Dialog "Upload erfolgreich"; Fehler mit Meldung.

---

## 5. Netzwerkscanner (eSCL / AirScan)

- **Discovery** über Bonjour, parallel für `_uscans._tcp` (TLS) und `_uscan._tcp` (Klartext);
  Ergebnisse nach ID zusammenführen (TLS bevorzugt), nach Anzeigename sortieren.
  TXT-Records liefern Root-Pfad (`rs`), Modell (`ty`), Ort (`note`), eSCL-Version (`Vers`).
- **Fähigkeiten**: `GET http(s)://host:port/<rs>/ScannerCapabilities` (XML) → je Quelle
  (Platen = Flachbett, Adf = Einzug, AdfDuplex) Farbmodi (RGB24/48 → Farbe, Grayscale8/16 →
  Graustufen, BlackAndWhite1 → SW), Auflösungen, Formate (PDF?). Kamera-Quellen ignorieren.
  Fehlschlag → Fallback: Flachbett, alle Farbmodi, 150/200/300/600 dpi, PDF.
- **Defaults**: Einzug bevorzugt, sonst erste Quelle; Farbe; Auflösung nächstliegend zu 300;
  PDF, falls unterstützt, sonst JPEG.
- **Scan-Ablauf**: `POST /<rs>/ScanJobs` mit ScanSettings-XML (Quelle, Version, MIME, Auflösung,
  Farbmodus – nächster vom Scanner unterstützter, Duplex bei AdfDuplex) → `Location` = Job-URL;
  wiederholt `GET <job>/NextDocument` bis **404** (keine weiteren Seiten); **503** = beschäftigt →
  bis 3× mit 1 s Pause wiederholen. Gesamt-Timeout 300 s. Bei Fehler Job freigeben (DELETE).
  Keine Seiten → Fehler "keine Seiten".
- Ergebnis: Seiten (PDF/JPEG) werden zu einem PDF zusammengeführt und ins Upload-Formular gegeben.
- Benötigt Local-Network-Berechtigung und Bonjour-Service-Einträge in der Info.plist.

---

## 6. ASN-Barcode-Scanner

- Live-Kamera (VisionKit `DataScannerViewController`), erkennt Barcodes/QR.
- Ein erkannter Text ergibt eine ASN, wenn er auf eines der Muster passt (ganzer String):
  1. `(?:ASN)?(\d+)`
  2. `^<barcode_asn_prefix>(\d+)$` – Präfix aus `/api/config/` (Regex-escaped), falls vorhanden
  3. `^(?:https?://)?<server-host>/asn/(\d+)/?$`
- Für jede ASN Dokument per `archive_serial_number=` suchen und als Overlay anzeigen
  (Titel, Thumbnail; "keine ASN", "kein Dokument mit dieser ASN", Fehler). Antippen öffnet das
  Dokument; Haptik bei Treffer.
- Scanner pausieren, wenn ein Detail-Sheet darüber liegt.

---

## 7. Anonyme Nutzungsstatistik

**Opt-in, standardmäßig aus.** Ausschalten löscht sofort alle lokalen Zähler.

### 7.1 Transport
- `POST https://usage.swift-paperless.app/t/health` und `…/t/feature`, JSON, über eine ephemere
  Session: keine Cookies, kein Cache, keine Credentials, `User-Agent: swift-paperless-telemetry`,
  `Accept-Language: *`, Timeout 30 s. Fehler → verwerfen (kein Retry-Stau).

### 7.2 Health-Ping (≤ 1× pro UTC-Tag, beim ersten App-Öffnen)
```json
{ "channel": "appstore", "app": "1.12.0", "ios": "18.3", "device": "iPhone", "lang": "en",
  "backend": "2.14.3", "api": 9, "docs": "1k-10k", "auth": "token",
  "client_cert": false, "custom_headers": false, "servers": "1",
  "install_age": "<1y", "first_month": false, "first_week": true }
```
Werte: `channel` appstore|testflight|dev; `device` iPhone|iPad|Mac; `ios` ohne Patch-Version;
`lang` nur Sprache; `backend` ohne Build-Tags; `docs` `<1k`|`1k-10k`|`10k+`;
`auth` password|token|sso|none; `servers` `1`|`2+`;
`install_age` `<7d`|`<30d`|`<1y`|`1y+`|`existing` (wenn erst später eingewilligt).
`first_month`/`first_week`: erste Meldung im UTC-Monat bzw. in der UTC-Woche (Montag-Start).

### 7.3 Feature-Ping (für den jüngsten abgeschlossenen aktiven Tag, max. 30 Tage zurück)
```json
{ "channel": "appstore", "day": "2026-11-06",
  "features": { "document_edit": "10+", "search": "2-9", "filter": "1" },
  "available": [ "saved_view", "search", "filter", "document_edit", "document_share",
                 "scan_started", "scan_uploaded", "import_started", "import_uploaded",
                 "network_scan_uploaded", "share_extension_uploaded", "shortcut_uploaded", "notes" ],
  "errors": [ "timeout" ] }
```
Zähl-Buckets `1` | `2-9` | `10+`. Fehlerkategorien: `tls`, `auth`, `timeout`, `unreachable`,
`backend_too_old`, `other`. Zählen erfolgt prozessübergreifend (App, Extension, Intent) in der
App Group, pro UTC-Tag; ältere Tage verfallen.

### 7.4 Collector (Teil des Projekts)
Kleiner Python/FastAPI-Dienst: nimmt beide Pings an (`204`), validiert gegen ein gemeinsames
Schema (`telemetry-schema.json`), zerlegt jeden Ping sofort in unabhängige Zähler pro Feld
(keine korrelierten Tupel, keine IPs), SQLite-Speicher, separates read-only Dashboard mit
OIDC-Login, optional Prometheus-Metriken.

---

## 8. Sonstige externe Dienste
- **Release Notes / What's New**: GitHub-API `GET /repos/<owner>/<repo>/releases?per_page=250` (Feld `body` = Markdown, `name`/`body` können `null` sein; lokal gecacht);
  optional YAML-Frontmatter mit paginierten "Karten" (Titel, Icon, Kurztext, Details).
- **Tip Jar**: StoreKit-In-App-Käufe (mehrere Trinkgeld-Produkte).
- **Feedback**: Mail-Composer mit vorbefüllter Versionsinfo; Link auf GitHub-Issue-Vorlage.
- **Doku-Links** auf `https://swift-paperless.app/...` (Zertifikate, Berechtigungen, lokales
  Netzwerk, OIDC, Deep Links, Datenschutz, Nutzungsstatistik).
