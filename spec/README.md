# Swift Paperless – Nachbau-Spezifikation

Diese Spezifikation beschreibt **Swift Paperless** vollständig genug, damit ein Agent (oder ein
Mensch) die App **ohne Rückgriff auf den bestehenden Quellcode** neu bauen kann. Sie beschreibt
*was* die App tut und *wie* sie mit dem Server spricht, nicht wie der aktuelle Code aufgebaut ist.
Code-Schnipsel kommen nur dort vor, wo ein Wire-Format (JSON, HTTP, Regex) exakt festgelegt werden
muss.

## Was ist Swift Paperless?

Ein nativer iOS/iPadOS-Client (läuft auch auf macOS als "Designed for iPad"/Catalyst) für
[Paperless-ngx](https://github.com/paperless-ngx/paperless-ngx), ein selbst gehostetes
Dokumentenmanagementsystem. Die App hat **kein eigenes Backend und kein Konto-System**: Sie spricht
ausschließlich mit dem Paperless-ngx-Server, den der Nutzer einträgt (plus optional anonymer
Nutzungsstatistik, siehe [05-integrationen.md](05-integrationen.md#7-anonyme-nutzungsstatistik)).

Kernfunktionen in einem Satz: Dokumente durchsuchen, filtern, ansehen, bearbeiten, hochladen
(Kamera-Scan, Netzwerkscanner, Fotos, Dateien, Share-Sheet, Shortcuts), Stammdaten verwalten,
mehrere Server parallel nutzen und große Teile der Bibliothek offline vorhalten.

## Dokumente dieser Spezifikation

| Datei | Inhalt |
|---|---|
| [01-features.md](01-features.md) | Vollständiger Feature-Katalog aus Nutzersicht, Screen für Screen |
| [02-architektur.md](02-architektur.md) | Zielarchitektur: Module, Datenfluss, Offline-Cache, Sync, Persistenz, Hintergrundaufgaben, Sicherheit |
| [03-api.md](03-api.md) | Paperless-ngx REST-API, wie die App sie nutzt: Versionierung, Auth, alle Endpunkte, JSON-Formen, Statuscodes, Versions-Feature-Gates, Eigenheiten |
| [04-filter.md](04-filter.md) | Filtermodell, Filter-Regeln (`rule_type`-Tabelle), Query-Parameter-Kodierung, Saved Views, Custom-Field-Queries, Suche (Legacy vs. Tantivy) |
| [05-integrationen.md](05-integrationen.md) | Login-Flows (Passwort/TOTP, Token, ohne, OIDC/PKCE, mTLS), Deep Links, Share-Extension, Shortcuts/App Intents, Netzwerkscanner (eSCL), ASN-Barcode-Scanner, Telemetrie-Protokoll |

## Technische Eckdaten (Ist-Stand, als Orientierung)

- Plattform: iOS/iPadOS 17.0+ (Haupt-App und Share-Extension), Mac Catalyst.
- UI: SwiftUI; iOS-26-"Liquid Glass"-Look wird unterstützt, ältere iOS-Versionen bekommen Fallbacks.
- Bundle-ID: `com.paulgessinger.swift-paperless`; Share-Extension `…​.ShareExtension`;
  App Group `group.com.paulgessinger.swift-paperless` (geteilte DB, Dateien, Einstellungen, Keychain).
- Persistenz: SQLite (über GRDB) in der App Group; Tokens in der Keychain.
- Eingesetzte Bibliotheken (ersetzbar): GRDB (SQLite), Nuke (Bild-/Thumbnail-Pipeline),
  swift-markdown-ui (Release Notes), SwiftESCL (eSCL/AirScan-Netzwerkscanner), swiftui-toasts.
- Unterstützte Server: Paperless-ngx **≥ 1.14.1**, API-Versionen **3 bis 10** (Header-gesteuert,
  siehe API-Doku). Neuere Server-Features werden per Versions-Gate zugeschaltet.
- Lokalisierung: ~12 Sprachen über String Catalogs (Crowdin).

## Empfohlene Nachbau-Reihenfolge

1. **Netzwerkschicht + API-Modelle** ([03-api.md](03-api.md)): URL-Ableitung, Versionserkennung,
   Auth-Header, Paging, Fehlerklassifikation, alle Endpunkte.
2. **Login** ([05-integrationen.md §1](05-integrationen.md#1-login-und-authentifizierung)) und
   Mehrserver-Verwaltung.
3. **Dokumentliste + Filter** ([04-filter.md](04-filter.md)), Saved Views.
4. **Dokumentdetail + Bearbeiten**, Notizen, Metadaten, Share-Links, Permissions.
5. **Upload-Wege**: Kamera-Scan, Fotos, Dateien, Share-Extension, Shortcut, Netzwerkscanner.
6. **Stammdatenverwaltung**, Papierkorb, Tasks.
7. **Offline-Cache und Sync** ([02-architektur.md](02-architektur.md)) – der aufwendigste Teil;
   eine erste Version kann rein online arbeiten.
8. Deep Links, App-Sperre, Einstellungen, Telemetrie, What's New.

## Begriffe

| Begriff | Bedeutung |
|---|---|
| **Element / Stammdaten** | Tags, Korrespondenten, Dokumenttypen, Speicherpfade, Saved Views, Custom Fields, Benutzer, Gruppen |
| **Inbox-Tag** | Tag mit `is_inbox_tag = true`; Paperless weist ihn neuen Dokumenten zu |
| **ASN** | Archive Serial Number – fortlaufende Nummer, oft per Barcode auf dem Papier |
| **Saved View** | Serverseitig gespeicherte Filter+Sortierung |
| **Archive / Original** | Paperless speichert das Original und (meist) eine OCR-PDF-"Archiv"-Version |
| **Version** | Ab Paperless-ngx 3.x kann ein Dokument mehrere Datei-Versionen haben |
| **Task** | Server-Hintergrundjob, v. a. `consume_file` nach einem Upload |
| **Server / Connection** | Ein vom Nutzer eingerichteter Paperless-Zugang (URL + Benutzer + Credential) |
