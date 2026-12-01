# 01 – Feature-Katalog

Alles, was die App aus Nutzersicht kann, gegliedert nach Bereichen. API-Details stehen in
[03-api.md](03-api.md), Filterdetails in [04-filter.md](04-filter.md).

---

## 1. Onboarding und Login

### 1.1 Willkommensseite
- Neuinstallationen sehen vor dem Login eine kurze Willkommensseite (paginiertes "Deck"), die erklärt,
  dass die App einen **eigenen Paperless-ngx-Server** braucht.
- Optional: Opt-in zur anonymen Nutzungsstatistik wird hier angeboten (standardmäßig aus).

### 1.2 Login-Bildschirm (mehrstufig)
1. **Server-URL**
   - Eingabe ohne Schema; Umschalter `https://` / `http://` (Standard https). Tippt der Nutzer ein
     Schema mit ein, wird es erkannt, entfernt und der Umschalter gesetzt.
   - Unterpfade (`https://example.com/paperless`) werden unterstützt.
   - Live-Prüfung mit 1 s Debounce: Erreichbarkeit, unterstützte API-Version (siehe
     [05-integrationen.md §1.2](05-integrationen.md#12-server-prüfung-vor-dem-login)).
   - Statusanzeige: leer / prüft / gültig / Fehler mit Erklärung (ungültige URL, ungültiges Schema,
     leerer Host, Server zu alt, Zertifikatsfehler, lokales Netzwerk verweigert, Timeout,
     DNS-Fehler, unerwarteter Statuscode mit Server-`detail`).
   - Erkennt lokale Adressen (localhost, 127.0.0.1, 10/8, 172.16/12, 192.168/16) und zeigt bei
     "Local Network denied" einen Hinweis auf die iOS-Einstellung.
   - **Erweiterte Optionen**:
     - **Eigene HTTP-Header** (Key/Value-Liste, z. B. für Reverse-Proxy-Auth / Cloudflare Access).
       Warnung, wenn `Authorization` als eigener Header gesetzt wird. Keys mit Leerzeichen oder leer
       werden ignoriert.
     - **Client-Zertifikat (mTLS)**: Auswahl einer importierten Identität (PKCS#12, siehe 8.6).
2. **Anmeldemethode** (Auswahl):
   - **Benutzername + Passwort** → API-Token wird geholt; bei aktivierter 2FA erscheint ein
     TOTP-Feld (6-stellig oder 8-stelliger Recovery-Code).
   - **API-Token** direkt einfügen.
   - **Keine Anmeldung** (Server mit Auto-Login, reine mTLS-/Proxy-Auth).
   - **OIDC / Single Sign-On** (nur sichtbar, wenn der Server OIDC-Provider meldet; Paperless ≥ 3.0).
     Pro Provider ein Button mit Name und Favicon des Identity-Providers. Danach ggf. TOTP.
3. Nach erfolgreicher Anmeldung: aktueller Benutzer wird geladen (`/api/ui_settings/`),
   der serverseitige App-Titel (`PAPERLESS_APP_TITLE`) wird als Anzeigename übernommen, Token in die
   Keychain, Verbindung gespeichert und aktiviert.

### 1.3 Re-Authentifizierung
- Liefert der Server später 401 (Token ungültig), wird der Server als "needs auth" markiert und ein
  **Reauth-Sheet** angeboten, das URL/Header/Zertifikat übernimmt und nur das Credential neu abfragt
  (alle vier Methoden inkl. OIDC+TOTP).

### 1.4 Ladebildschirm
- Beim Start ein Ladebildschirm; nach kurzem Timeout erscheinen Optionen "Server wechseln" und
  "Abmelden", falls der aktive Server nicht antwortet.

---

## 2. Mehrere Server

- Beliebig viele Server-Verbindungen; eine ist **aktiv**. Wechsel über das Menü in der
  Dokumentliste oder in den Einstellungen ("Connections").
- Pro Verbindung gespeichert: URL, Benutzer (id, username, superuser, groups), Anzeigename,
  eigene Header, Name der mTLS-Identität, Auth-Methode, Offline-Modus, "Sync over cellular",
  zuletzt bekannte API-/Backend-Version, "needs auth"-Flag. Token separat in der Keychain.
- Verbindung trennen ("Disconnect") löscht Token, Cache-Daten und Dateien dieses Servers.
- Alle Server werden im Hintergrund synchronisiert (nicht nur der aktive), damit ein Wechsel sofort
  Daten zeigt.
- Anzeige pro Server in den Einstellungen: URL, Benutzer, Backend-Version, API-Version, Hinweis bei
  nicht unterstützter Version, Hinweis wenn ein Update verfügbar ist (`/api/remote_version/`).

---

## 3. Dokumentliste (Hauptbildschirm)

### 3.1 Darstellung
- Liste von Dokumentzellen: Thumbnail, Titel, Erstellungsdatum, Korrespondent, Dokumenttyp,
  Speicherpfad, Tags (farbige Chips, Textfarbe abhängig von Luminanz: Luminanz < 0,53 → weiß, sonst
  schwarz), ASN, Anzahl Notizen, Owner (wenn ≠ aktueller Benutzer), Offline-Status-Icon.
- Infinite Scroll (Seitengröße 250), Pull-to-Refresh.
- Platzhalterzeilen für Dokumente, die zur Liste gehören, aber noch nicht geladen sind.
- Leere Zustände: "Keine Dokumente", "Liste konnte nicht geladen werden – Erneut versuchen",
  "Teilweise geladen"-Hinweis, "Keine Berechtigung".
- **Navigation-Titel = Saved-View-Auswahl**: Tippen öffnet Menü mit allen Saved Views, "Alle
  Dokumente" und der virtuellen Ansicht **"Offline behalten"** (Kept offline).
- Banner für Verbindungsstatus (offline / Server nicht erreichbar).
- **iPad / große Displays**: Mehrspalten-Layout (Liste + Dokument nebeneinander), Spaltenbreiten
  bleiben erhalten; Faltgeräte (iPhone "Duo"/Fold) werden speziell behandelt (Liste neben Dokument
  auf dem inneren Display).

### 3.2 Zell-Aktionen
- **Swipe von links**: "Inbox-Tags entfernen" (nur wenn das Dokument Inbox-Tags hat; Full-Swipe
  erlaubt). Fehler werden gemeldet.
- **Swipe von rechts**: Löschen (mit optionaler Bestätigung, Einstellung).
- **Kontextmenü**: Bearbeiten, Inbox-Tags entfernen, Offline behalten / nicht mehr offline
  behalten, Löschen.

### 3.3 Suche
- Suchleiste mit Lade-Indikator. Suchmodi: **Titel**, **Titel & Inhalt**, **Erweitert**
  (Volltext-Query-Syntax von Paperless). Modus "Nur Inhalt" wird nicht mehr angeboten, bleibt aber
  für bestehende Filter/Links funktionsfähig.
- Standard-Suchmodus ist in den Einstellungen wählbar (Default: Titel & Inhalt).

### 3.4 Filterleiste
- Horizontale Leiste von Filter-Chips über der Liste; jeder Chip öffnet ein Filter-Sheet:
  - **Tags**: beliebige Auswahl; Modus "eines davon" (ODER) oder "alle" (UND) mit Ausschluss
    einzelner Tags (nur im UND-Modus); "keine Tags".
  - **Korrespondent / Dokumenttyp / Speicherpfad / Owner**: "beliebig", "nicht zugewiesen",
    "eines von [Liste]" oder "keines von [Liste]".
  - **ASN**: beliebig / ohne ASN / mit ASN / gleich N / größer N / kleiner N.
  - **Datum** (erstellt, hinzugefügt, geändert): beliebig, relativer Bereich (innerhalb 1 Woche,
    1 Monat, 3 Monate, 1 Jahr; dieses Jahr, dieser Monat, heute, gestern, vorige
    Woche/Monat/Quartal/Jahr – Letztere je nach Server-Version) oder Von–Bis.
  - **Custom Fields**: Baum-Editor für verschachtelte Abfragen (UND/ODER-Gruppen, Ausdrücke mit
    Operatoren `exists`, `isnull`, `exact`, `gt`, `gte`, `lt`, `lte`, `in`, `contains`,
    `icontains`), typabhängige Werteingabe.
  - **Duplikate**: mit / ohne Duplikate (Paperless ≥ 3.2).
  - **Sortierung**: Feld + Richtung (siehe [04-filter.md §6](04-filter.md#6-sortierung)),
    inkl. Custom Fields als Sortierfeld.
- Chips zeigen aktiven Zustand; Anzahl aktiver Regeln; "Filter zurücksetzen".
- **Filterleiste konfigurierbar** (Einstellungen): Reihenfolge und Sichtbarkeit der Chips.
- Ist eine Saved View aktiv und der Filter wurde verändert, wird das angezeigt; Aktionen:
  "Änderungen in Saved View speichern", "Als neue Saved View speichern", "Verwerfen".

### 3.5 Toolbar
- **"+"-Menü**: Dokument scannen (Kamera), Netzwerkscanner, Datei importieren, Fotos importieren.
- **ASN-Scanner-Button**: Live-Kamera-Barcode-Scanner, springt zum Dokument mit dieser ASN.
- **Tasks-Indikator**: zeigt laufende Verarbeitungs-Tasks des Servers.
- **Einstellungen**, Server-Wechsel, Abmelden.

---

## 4. Dokumentdetail

### 4.1 Ansicht
- PDF-Vorschau (PDFKit) mit Seitenindikator, Seitenzahl; **Suche im PDF** (Treffer hervorgehoben,
  vor/zurück). Nicht-PDF-Dateien über QuickLook.
- Falls die Datei schon lokal liegt, sofort anzeigen; parallel beim Server nachfragen, ob sich die
  Datei geändert hat (kleiner Spinner neben der Seitenzahl), ggf. ersetzen.
- Download-Fortschrittsbalken.
- Metadatenleiste/Sheet mit allen Feldern; jedes Feld einzeln antippbar → eigenes Edit-Sheet.
- Pull-to-Refresh (bzw. Toolbar-Button auf iPad): lädt Dokument, neue Version, Notizen, Metadaten,
  Vorschläge und Berechtigungen neu.
- Read-only-Hinweise: "keine globale Änderungsberechtigung", "nicht Eigentümer", "gehört Benutzer X".
- Die untere Leiste kann per Wischen ausgeblendet werden.

### 4.2 Bearbeitbare Felder (je ein Sheet)
| Feld | Details |
|---|---|
| Titel | Freitext |
| Tags | Mehrfachauswahl mit Suche, hierarchische Tags (Eltern/Kinder), **Quick-Add** (neuen Tag direkt aus dem Suchtext anlegen), Vorschläge des Servers hervorgehoben |
| Korrespondent | Einzelauswahl mit Suche, "nicht zugewiesen", Quick-Add, Vorschläge |
| Dokumenttyp | wie Korrespondent |
| Speicherpfad | wie Korrespondent |
| Erstellungsdatum | Datums-Picker (nur Datum), Datumsvorschläge des Servers |
| ASN | Zahl; Button "nächste freie ASN"; Prüfung, ob die ASN schon vergeben ist (mit Link zum Dokument) |
| Owner | Benutzer oder "niemand" |
| Berechtigungen | Ansehen/Ändern je für Benutzer- und Gruppenlisten |
| Custom Fields | Felder hinzufügen/entfernen; typabhängige Editoren (s. 4.3) |
| Notizen | Liste mit Autor + Zeit, hinzufügen, löschen |

Speichern sendet das gesamte Dokument per PATCH (siehe API). Deep Links können ein bestimmtes
Edit-Sheet direkt öffnen bzw. schließen.

### 4.3 Custom-Field-Typen und Editoren
| Typ (`data_type`) | Editor / Wert |
|---|---|
| `string` | einzeiliger Text |
| `longtext` | mehrzeiliger Text |
| `url` | URL, mit Öffnen-Button |
| `date` | Datum (`YYYY-MM-DD`) |
| `boolean` | Schalter |
| `integer` | Ganzzahl |
| `float` | Dezimalzahl |
| `monetary` | Betrag + Währung; Wire-Format String `^([A-Z]{3})?\d+(\.\d{1,2})?$`, z. B. `"EUR12.50"` oder `"12.5"`; Default-Währung aus `extra_data.default_currency`, sonst Gerätewährung |
| `select` | Auswahl aus `extra_data.select_options` (`{id, label}`); Wert = Options-`id` als String |
| `documentlink` | Liste verlinkter Dokument-IDs; Suche nach Dokumenten; Selbstverlinkung verhindert |
| unbekannter Typ | wird angezeigt, aber nicht editierbar, und blockiert das Speichern nicht |

### 4.4 Weitere Detail-Aktionen
- **Teilen**: Original oder Archiv-PDF als Datei (Dateiname: `YYYY-MM-DD Korrespondent Titel.ext`,
  max. 255 Bytes, verbotene Zeichen `/ \ : * ? " < > |` und Steuerzeichen → `-`; Endung aus MIME-Typ).
- **Links kopieren/teilen**: Web-UI-Link `…/documents/{id}` und App-Deep-Link
  `x-paperless://v1/document/{id}` (mit/ohne `server=`).
- **Share-Links** (öffentliche Links): auflisten, erstellen (Original/Archiv, Ablaufdatum: nie oder in 1 / 7 / 30 Tagen),
  Link kopieren, löschen.
- **Metadaten**: Original-/Archiv-Dateiname, Größe, MIME, Checksummen, Sprache, technische
  Datei-Metadaten.
- **Duplikate** (Paperless ≥ 3.x): Liste der Dokumente mit identischem Inhalt, öffnbar.
- **Versionen**: Die App zeigt immer die neueste Version (höchste Versions-ID).
- **Offline behalten** / nicht mehr offline behalten.
- **Löschen** (optional mit Bestätigung) → landet im Papierkorb des Servers.

---

## 5. Dokumente hinzufügen

### 5.1 Quellen
- **Kamera-Dokumentenscanner** (VisionKit `VNDocumentCameraViewController`): mehrseitig, ergibt
  ein PDF.
- **Netzwerkscanner** (eSCL/AirScan, Bonjour-Suche; Flachbett/Einzug/Duplex, Farbe/Graustufen/SW,
  Auflösung, PDF oder JPEG) – siehe [05-integrationen.md §5](05-integrationen.md#5-netzwerkscanner-escl--airscan).
- **Dateien** (Document Picker, Mehrfachauswahl).
- **Fotos** (Photo Picker).
- **Share-Sheet** anderer Apps (Share-Extension).
- **Shortcuts-Aktion** "Upload Document" (ohne App zu öffnen).
- **Home-Screen-Quick-Action** "Scannen".

### 5.2 Upload-Formular
- Vorschau der Datei, Felder: Titel (optional "Original-Dateiname als Titel verwenden", Einstellung
  wird gemerkt), Korrespondent, Dokumenttyp, Speicherpfad, Tags, Erstellungsdatum, ASN (mit "nächste
  ASN"), Custom Fields (nur Paperless ≥ 2.19), Owner/Berechtigungen.
- **Standard-Upload-Tags pro Server** (Einstellung) werden vorausgewählt.
- Mehrere Dateien → nacheinander, Titel zeigt "(2 / 5)".
- Nach dem Upload: Erfolgs-Overlay; der Server erzeugt einen `consume_file`-Task, den die App
  verfolgt.
- Fehler "Datei zu groß" (HTTP 413) wird gesondert gemeldet.

---

## 6. Tasks (Verarbeitung auf dem Server)

- Toolbar-Indikator mit Anzahl laufender `consume_file`-Tasks; Polling während aktiv.
- Task-Liste: Dateiname, Status (PENDING, STARTED, SUCCESS, FAILURE, RETRY, REVOKED), Zeitpunkte,
  Ergebnis/Fehlermeldung, Link auf erzeugtes Dokument bzw. bei Duplikat-Fehlern auf das existierende
  Dokument.
- Fehlgeschlagene Tasks werden gemeldet (z. B. Duplikat).
- Tasks quittieren (einzeln / alle) → verschwinden aus der Liste.

---

## 7. Stammdatenverwaltung (Einstellungen → Organisation)

Für **Tags, Korrespondenten, Dokumenttypen, Speicherpfade, Saved Views** jeweils:
- Liste mit Suche, Anzahl Dokumente (wo der Server sie liefert), sortiert case-insensitiv nach Name.
- Anlegen, Bearbeiten, Löschen (Swipe / Edit-Modus); Elemente bleiben sichtbar, bis das Löschen
  erfolgreich war.
- Gemeinsame Felder: Name, **Matching** (Algorithmus `none(0)`, `any(1)`, `all(2)`, `literal(3)`,
  `regex(4)`, `fuzzy(5)`, `auto(6)` + Match-Text + case-insensitiv), Owner + Berechtigungen beim
  Anlegen.
- Tags zusätzlich: Farbe (Hex), Inbox-Tag, Eltern-Tag (verschachtelte Tags, Baumdarstellung).
- Speicherpfade zusätzlich: Pfad-Template.
- Saved Views: Name, Auf Dashboard zeigen, In Seitenleiste zeigen, Sortierung, Filterregeln,
  Owner/Berechtigungen (≥ API 10).
- Custom Fields werden gelesen (nicht verwaltet).
- Alles respektiert die Benutzerrechte (Buttons ausblenden/deaktivieren, wenn `add_*`, `change_*`,
  `delete_*` fehlen).

---

## 8. Einstellungen

### 8.1 Präferenzen
- Standard-Sortierfeld (Default `added`), Standard-Sortierreihenfolge (Default absteigend),
  Standard-Suchmodus (Default Titel & Inhalt) – wirken sofort.
- Löschbestätigung für Dokumente (Default an).
- **Biometrische App-Sperre** (Face ID / Touch ID; Default aus). Beim Wechsel in den Hintergrund
  wird der Inhalt verdeckt, nach Rückkehr Entsperrung nötig.
- Filterleisten-Konfiguration.
- Standard-Upload-Tags (pro Server).
- Untere Leiste im Detail standardmäßig ausblenden.

### 8.2 Offline & Sync (pro Server)
- **Offline-Browsing-Modus**: *Zuletzt angesehen* (Default) oder *Gesamte Bibliothek*.
  Umschalten auf "Zuletzt angesehen" fragt nach und löscht die dafür heruntergeladenen Daten.
  Empfehlung abhängig von Bibliotheksgröße.
- **Sync über Mobilfunk** (Default aus); Low-Data-Mode pausiert immer.
- Statusanzeige: aktueller Sync-Schritt mit Fortschritt (Stammdaten → Abgleich → Bibliothek →
  Details → Volltexte → Dateien), "zuletzt aktualisiert", fehlgeschlagene Teile mit Grund,
  Anzahl Dateien lokal / im Download, Anzahl offline behaltener Dokumente.
- Speicherbelegung: Datenbank, Dokumente, Thumbnails.
- Übertragene Datenmenge nach Kategorie (API, Thumbnails, Dokumente, Hintergrund-Download, Sonstiges).

### 8.3 Verbindungen
- Liste aller Server, aktiv wählen, hinzufügen, trennen, Details (Versionen, Benutzer, Header,
  Zertifikat).

### 8.4 Papierkorb
- Gelöschte Dokumente des Servers auflisten; einzeln/mehrfach wiederherstellen oder endgültig
  löschen; "Papierkorb leeren".

### 8.5 Berechtigungen
- Anzeige der Berechtigungsmatrix des aktuellen Benutzers (Ressource × view/add/change/delete).

### 8.6 TLS-Identitäten (mTLS)
- PKCS#12-Datei (`.p12`) importieren (mit Passwort), in der Keychain unter einem Namen ablegen,
  auflisten, löschen. Hinweis: Export mit `openssl … -legacy` nötig.

### 8.7 Sonstiges
- **App-Icon wechseln** (mehrere alternative Icons).
- **Tip Jar** (In-App-Käufe/Trinkgeld über StoreKit).
- **What's New / Release Notes**: nach einem Update automatisch; Inhalte werden von GitHub geladen
  (Markdown), optional als paginiertes Deck mit Karten.
- **Anonyme Nutzungsstatistik**: an/aus, "Was wird gesendet" (zeigt exaktes JSON).
- **Logs**: App-Logs anzeigen, filtern, exportieren (auch aus der Share-Extension).
- **Feedback**: E-Mail an den Entwickler mit Versionsinfo; Bug-Report auf GitHub.
- Datenschutz-Seite, Bibliotheken/Lizenzen, Dokumentation, App-Version.
- **Debug-Menü** (versteckt): Sync-Läufe Schritt für Schritt, Datenbankstatistik, Telemetrie-Debug,
  Cache leeren u. a.

---

## 9. Offline-Fähigkeiten

- Alle Stammdaten und alle Dokument-Metadaten werden lokal gespiegelt (in beiden Modi).
- **Zuletzt angesehen**: geöffnete Listen werden vollständig gecacht; geöffnete Dokument-PDFs
  werden innerhalb eines Budgets von **500 MB** gehalten (LRU); Thumbnails separates Budget
  **200 MB**.
- **Gesamte Bibliothek**: jede Saved View und die Standardliste, alle Notizen, Datei-Metadaten,
  Volltexte und **alle Archiv-PDFs** werden vorab heruntergeladen (Hintergrund-Downloads, auch bei
  geschlossener App, standardmäßig nur WLAN, pausiert bei wenig Speicher).
- **Offline behalten** (einzelne Dokumente oder ganze Saved Views): sofort herunterladen, auf jeder
  Verbindung; nie vom Budget entfernt; folgt neuen Versionen.
- Offline gelesene Daten werden mit einem Offline-Hinweis angezeigt. Schreibende Aktionen
  funktionieren **nicht offline** – sie schlagen mit klarer Meldung fehl ("nicht gespeichert" bzw.
  "unklar, ob gespeichert", wenn die Verbindung mitten im Request abbrach). Es gibt **keine
  Offline-Schreib-Warteschlange**.
- Auf dem Server gelöschte Dokumente verschwinden lokal beim nächsten Abgleich.

---

## 10. Fehlerbehandlung (UX-Regeln)

- Verbindungsfehler werden klassifiziert: Gerät offline, Host nicht gefunden, Server antwortet
  nicht (Timeout), Verbindung abgebrochen, TLS/Zertifikat, lokales Netzwerk verweigert.
- Berechtigungsfehler nennen die verweigerte Operation ("Löschen nicht erlaubt") und das Objekt.
- 401 → Reauth-Angebot; 406 → "Server-/API-Version nicht unterstützt" (nach automatischem
  Neu-Prüfen der Version).
- Fehler werden als Toast/Overlay gezeigt, mit Link zur passenden Doku-Seite, wo sinnvoll
  (z. B. Mindestberechtigungen, Zertifikate, lokales Netzwerk).
- Fehlgeschlagene Ladevorgänge werden automatisch wiederholt, wenn ein VPN (z. B. Tailscale) die
  Verbindung herstellt und ca. eine Minute lang nach App-Start/Vordergrund.
- Mindestberechtigung des Paperless-Benutzers: **UI Settings** (view). Empfohlen ab Paperless 3.5:
  **View auf App Config** (sonst kein ASN-Barcode-Präfix).

---

## 11. Weitere Integrationen (Details in [05-integrationen.md](05-integrationen.md))

- **Deep Links** `x-paperless://v1/...` (Dokument öffnen/bearbeiten, Scan, Filter setzen/
  zurücksetzen/öffnen/schließen).
- **Share-Extension** (Upload aus jeder App).
- **App Intent / Shortcuts** "Upload Document" mit Server, Titel, Dokumenttyp, Korrespondent, Tags.
- **Home-Screen-Quick-Action** "Dokument scannen" (öffnet intern `x-paperless://v1/scan`).
- **Hintergrund-Aktualisierung** (BGTaskScheduler).
- **ASN-Barcode-Live-Scanner** (VisionKit DataScanner).
