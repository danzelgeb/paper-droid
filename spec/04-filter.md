# 04 – Filter, Suche, Sortierung, Saved Views

Paperless-ngx kennt zwei Darstellungen desselben Filters:
1. **Filterregeln** (`filter_rules`) – Liste `{rule_type: Int, value: String|null}`, gespeichert in
   Saved Views (und so von der Web-UI erzeugt).
2. **Query-Parameter** auf `GET /api/documents/`.

Die App hält intern einen strukturierten **Filterzustand** und konvertiert in beide Richtungen:
`Filterzustand → Regeln → Query-Parameter` sowie `Regeln (aus Saved View) → Filterzustand`.

---

## 1. Filterzustand (Domain-Modell)

| Feld | Typ / Werte |
|---|---|
| `correspondent`, `documentType`, `storagePath`, `owner` | `any` · `notAssigned` · `anyOf([ids])` · `noneOf([ids])` |
| `tags` | `any` · `notAssigned` · `anyOf([ids])` · `allOf(include: [ids], exclude: [ids])` |
| `searchText` + `searchMode` | Modus `title` · `content` (nur Altbestand) · `titleContent` · `advanced` |
| `asn` | `any` · `isNull` · `isNotNull` · `equalTo(n)` · `greaterThan(n)` · `lessThan(n)` |
| `date.created`, `date.added`, `date.modified` | `any` · `between(start?, end?)` (inklusiv) · `range(R)` |
| `customField` | Custom-Field-Query-Baum oder `any` (§5) |
| `duplicates` | `any` · `with` · `without` |
| `sorting` | Feld + Richtung (§6) |
| `savedView` | ID der Saved View, aus der der Zustand stammt (oder keine) |
| `remaining` | Regeln, die nicht verstanden wurden – **unverändert durchreichen** |

Relative Datumsbereiche `R`: `within(n, week|month|year)` (n negativ, z. B. −3 Monate),
`currentYear`, `currentMonth`, `today`, `yesterday`, `previousWeek`, `previousMonth`,
`previousQuarter`, `previousYear` (die "previous…"-Varianten und Filtern auf `modified` erst ab
Paperless 2.20).

Leerer Zustand ("alle Dokumente"): alles `any`, Suchmodus `title`, Sortierung ASN absteigend. Die
App überschreibt Sortierung und Suchmodus mit den Benutzereinstellungen
(Default: `added` absteigend, Suchmodus `titleContent`).

"Anzahl aktiver Filter" = Zahl der Felder ≠ `any` (Suchtext nicht leer zählt 1, Datum zählt 1).

---

## 2. Regeltypen (`rule_type`)

| ID | Name | Query-Parameter | Werttyp | mehrfach* |
|---:|---|---|---|:-:|
| 0 | title | `title__icontains` | String | |
| 1 | content | `content__icontains` | String | |
| 2 | asn | `archive_serial_number` | Zahl | |
| 3 | correspondent | `correspondent__id` (null → `correspondent__isnull=1`) | ID/null | |
| 4 | documentType | `document_type__id` (null → `document_type__isnull=1`) | ID/null | |
| 5 | isInInbox | `is_in_inbox` | Bool | |
| 6 | hasTagsAll | `tags__id__all` | Tag-ID | ✓ |
| 7 | hasAnyTag | `is_tagged` | Bool | |
| 8 | createdBefore | `created__date__lt` | Datum | |
| 9 | createdAfter | `created__date__gt` | Datum | |
| 10 | createdYear | `created__year` | Zahl | |
| 11 | createdMonth | `created__month` | Zahl | |
| 12 | createdDay | `created__day` | Zahl | |
| 13 | addedBefore | `added__date__lt` | Datum | |
| 14 | addedAfter | `added__date__gt` | Datum | |
| 15 | modifiedBefore | `modified__date__lt` | Datum | |
| 16 | modifiedAfter | `modified__date__gt` | Datum | |
| 17 | doesNotHaveTag | `tags__id__none` | Tag-ID | ✓ |
| 18 | asnIsnull | `archive_serial_number__isnull` | Bool | |
| 19 | titleContent | `title_content` | String | |
| 20 | fulltextQuery | `query` | String | ✓ |
| 21 | fulltextMorelike | `more_like_id` | Zahl | |
| 22 | hasTagsAny | `tags__id__in` | Tag-ID | ✓ |
| 23 | asnGt | `archive_serial_number__gt` | Zahl | |
| 24 | asnLt | `archive_serial_number__lt` | Zahl | |
| 25 | storagePath | `storage_path__id` (null → `storage_path__isnull=1`) | ID/null | |
| 26 | hasCorrespondentAny | `correspondent__id__in` | ID | ✓ |
| 27 | doesNotHaveCorrespondent | `correspondent__id__none` | ID | ✓ |
| 28 | hasDocumentTypeAny | `document_type__id__in` | ID | ✓ |
| 29 | doesNotHaveDocumentType | `document_type__id__none` | ID | ✓ |
| 30 | hasStoragePathAny | `storage_path__id__in` | ID | ✓ |
| 31 | doesNotHaveStoragePath | `storage_path__id__none` | ID | ✓ |
| 32 | owner | `owner__id` | Zahl | |
| 33 | ownerAny | `owner__id__in` | Zahl | ✓ |
| 34 | ownerIsnull | `owner__isnull` | Bool | |
| 35 | ownerDoesNotInclude | `owner__id__none` | Zahl | ✓ |
| 36 | customFieldsText | `custom_fields__icontains` | String | |
| 37 | sharedByUser | `shared_by__id` | Zahl | ✓ |
| 38 | hasCustomFieldsAll | `custom_fields__id__all` | Zahl | ✓ |
| 39 | hasCustomFieldsAny | `custom_fields__id__in` | Zahl | ✓ |
| 40 | doesNotHaveCustomFields | `custom_fields__id__none` | Zahl | ✓ |
| 41 | hasAnyCustomFields | `has_custom_fields` | Bool | |
| 42 | customFieldsQuery | `custom_field_query` | JSON-String (§5) | |
| 43 | createdTo | `created__date__lte` | Datum | |
| 44 | createdFrom | `created__date__gte` | Datum | |
| 45 | addedTo | `added__date__lte` | Datum | |
| 46 | addedFrom | `added__date__gte` | Datum | |
| 47 | mimeType | `mime_type` | String | |
| 48 | simpleTitle | `title_search` | String | |
| 49 | simpleText | `text` | String | |
| 50 | hasDuplicates | `has_duplicates` | Bool | |
| sonst | other(n) | – (nicht als Query senden, aber in Saved Views erhalten) | | |

\* **mehrfach**: Mehrere Regeln desselben Typs werden zu **einem** Query-Parameter zusammengefasst;
Werte sortiert, kommagetrennt (`tags__id__all=1,5,9`).

### 2.1 Wert-Kodierung
| Werttyp | in `filter_rules` (JSON `value`) | als Query-Parameter |
|---|---|---|
| Bool | `"true"` / `"false"` | `1` / `0` |
| Zahl/ID | `"5"` | `5` |
| ID/null | `"5"` oder `null` | `…__id=5` bzw. `…__isnull=1` |
| Datum | `"2024-03-01"` (UTC) | `2024-03-01` |
| String | wie er ist | URL-kodiert |
| customFieldsQuery | JSON-Text des Query-Baums | dito |

Lesen aus Saved Views: `value` kann String **oder** Zahl/Bool sein → in den erwarteten Typ
konvertieren; nicht konvertierbar → als "invalid"-Wert behalten (und, wo möglich, z. B. `"1,2,3"` als
ID-Liste interpretieren). Ungültiges Datum → invalid.

Beim **Anlegen eines `FilterRule`** müssen Regeltyp und Werttyp zusammenpassen (z. B. Datum nur
für Datumsregeln); sonst verwerfen.

---

## 3. Filterzustand → Regeln

Die Kodierung hängt vom Backend ab (**SearchApi**): `legacy` (< 3.0) oder `tantivy`
(API ≥ 10 / ≥ 3.0, Gate `tantivySimpleSearch`). Es gibt bewusst keine backend-neutrale Variante.

Reihenfolge der Erzeugung:
1. `remaining` übernehmen. Ist Suchtext gesetzt, Regeln vom Typ `fulltextMorelike` (21)
   verwerfen (Web-UI: Text-Suche und "ähnliche Dokumente" schließen sich aus).
2. **Suche** (wenn Text nicht leer und Modus ≠ advanced):

   | Modus | legacy | tantivy |
   |---|---|---|
   | title | 0 `title__icontains` | 48 `title_search` |
   | titleContent | 19 `title_content` | 49 `text` |
   | content | 1 `content__icontains` | 1 `content__icontains` |

   Tantivy-Server lehnen Requests mit **mehr als einem** index-basierten Parameter
   (`text`, `title_search`, `query`, `more_like_id`) mit **HTTP 400** ab. Daher:
   - enthält `remaining` bereits so eine Regel → Legacy-Kodierung verwenden;
   - gibt es einen **relativen Datumsbereich** (der als `query` kodiert wird), den Suchtext nicht
     als `text`/`title_search` senden, sondern **in die `query` einfalten** (Schritt 3).
3. **Volltext-Query** (Regel 20): Komponenten, kommagetrennt:
   - Suchtext, wenn Modus `advanced` (oder beim Einfalten aus Schritt 2);
   - `created:<R>`, `added:<R>`, `modified:<R>` für relative Bereiche, mit
     `within(n, unit)` → `[<n> <unit> to now]` (z. B. `[-3 month to now]`), Schlüsselwörter in
     Anführungszeichen: `"this year"`, `"this month"`, `"today"`, `"yesterday"`,
     `"previous week"`, `"previous month"`, `"previous quarter"`, `"previous year"`.
   - Beispiel: `rechnung,created:[-1 week to now],added:"this month"`.
4. **Korrespondent / Dokumenttyp / Speicherpfad**:
   `notAssigned` → Regel 3/4/25 mit `null`; `anyOf` → je ID Regel 26/28/30; `noneOf` → 27/29/31.
5. **Tags**: `notAssigned` → 7 (`is_tagged`) = false; `allOf` → je include 6, je exclude 17;
   `anyOf` → je ID 22.
6. **Owner**: `notAssigned` → 34 = true; `anyOf` → je ID 33; `noneOf` → je ID 35.
7. **Custom-Field-Query** (≠ any) → 42.
8. **ASN**: isNull → 18 = true; isNotNull → 18 = false; equalTo → 2; greaterThan → 23; lessThan → 24.
9. **Duplikate**: with → 50 = true; without → 50 = false (nur mit Gate senden).
10. **Datum `between`** (inklusiv): created → 44 (von) / 43 (bis); added → 46 / 45;
    modified → **16 mit (von − 1 Tag)** und **15 mit (bis + 1 Tag)**, weil es für `modified` nur
    exklusive Operatoren gibt.

### Zusätzliche Query-Parameter einer Dokumentliste
`page`, `page_size`, `truncate_content=true`, `full_perms=true` (oder `fields=…`),
`ordering` (§6) – siehe [03-api.md §3.1](03-api.md#31-liste-get-apidocuments).

Beispiel: Tags 1 UND 5, nicht 9, Korrespondent 7 oder 8, Titel-Suche "strom" (legacy), neueste
zuerst:
```
/api/documents/?page=1&truncate_content=true&page_size=250&full_perms=true
  &tags__id__all=1,5&tags__id__none=9&correspondent__id__in=7,8
  &title__icontains=strom&ordering=-created,id
```

---

## 4. Regeln → Filterzustand (Saved View laden, Deep Links)

Ausgehend vom leeren Zustand jede Regel einordnen:
- 0/48 → Suche Modus title; 19/49 → titleContent; 1 → content; 20 → advanced: aus dem Query-Text
  `created:…`, `added:…`, `modified:…`-Komponenten (getrennt durch Komma oder Leerzeichen,
  Klammern/Anführungszeichen beachten) herausparsen und als relative Datumsbereiche setzen; Rest
  (Tokens neu zusammengesetzt) = Suchtext. Nicht parsebare Datumskomponenten bleiben im Text.
- 3/4/25 mit null → notAssigned; mit ID → anyOf([id]). 26/28/30 → anyOf (IDs akkumulieren);
  27/29/31 → noneOf (akkumulieren). Kombination anyOf+noneOf ist ungültig → letzte gewinnt.
- 6 → tags allOf.include; 17 → allOf.exclude; 22 → anyOf; 7 = false → notAssigned.
- 32/33 → owner anyOf; 35 → noneOf; 34 = true → notAssigned.
- 42 → customField (JSON parsen; ungültig → remaining).
- 2/18/23/24 → ASN entsprechend; 23+24 zusammen → wird nicht als Bereich unterstützt (letzte gewinnt).
- 44/43/46/45 → `between` (Start/Ende zusammenführen); 16/15 → modified-`between` mit
  ±1 Tag Rückkorrektur.
- 50 → duplicates.
- Alles andere (inkl. unbekannter Typen, 5, 10–14, 21, 36–41, 47) → `remaining`.
- Sortierung kommt aus `sort_field`/`sort_reverse` der Saved View.

Rundlauf-Garantie: `rules(populate(rules))` soll semantisch gleich bleiben; unbekannte Regeln
dürfen nie verloren gehen (sonst zerstört Speichern die Saved View eines Web-UI-Nutzers).

Für Vergleiche ("Saved View verändert?") eine **normalisierte** Form nutzen (ID-Listen sortiert).

---

## 5. Custom-Field-Query (`custom_field_query`, Regel 42)

JSON-Baum, als String übertragen:
- **Logischer Knoten**: `["AND"|"OR", [ <knoten>, … ]]` (2-Element-Array)
- **Ausdruck**: `[<field_id>, "<op>", <arg>]` (3-Element-Array)
- **any** (kein Filter): `null`

Operatoren: `exists`, `isnull`, `exact`, `gt`, `gte`, `lt`, `lte`, `in`, `contains`, `icontains`.
Argument: String, Integer, Float oder Array davon (verschachtelbar), z. B. `true`/`false` als
String bei `exists`, `["2024-01-01","2024-12-31"]` bei Bereichen, Liste von Options-IDs bei `in`.

Beispiel:
```json
["AND", [[4, "gte", 100], ["OR", [[9, "exists", "true"], [11, "icontains", "abo"]]]]]
```

UI-Regeln: verfügbare Operatoren je Feldtyp einschränken (z. B. `gt/lt` nur für Zahlen/Datum/
Geld, `in` für select/documentlink, `icontains` für Text); Select-Optionen per Label anzeigen,
nicht per ID.

---

## 6. Sortierung

| Anzeige | `ordering`-Wert / `sort_field` |
|---|---|
| ASN | `archive_serial_number` |
| Korrespondent | `correspondent__name` |
| Titel | `title` |
| Dokumenttyp | `document_type__name` |
| Erstellt | `created` |
| Hinzugefügt | `added` |
| Geändert | `modified` |
| Speicherpfad | `storage_path__name` |
| Owner | `owner` |
| Notizen | `notes` |
| Seitenzahl | `page_count` |
| Relevanz (Suche) | `score` |
| Custom Field | `custom_field_<id>` |
| sonstiges | Rohwert durchreichen |

Absteigend = `-` vor dem Feld (`sort_reverse: true` in Saved Views). Für vollständiges Paging
`,id` anhängen (ohne doppeltes `id`).

---

## 7. Saved Views

- Liste über `/api/saved_views/` (siehe API). Auswahl im Navigationstitel der Dokumentliste.
- Sichtbarkeit: < API 10 über `show_on_dashboard`/`show_in_sidebar`; ≥ API 10 zusätzlich/
  stattdessen über `ui_settings.settings.saved_views.dashboard_views_visible_ids` /
  `sidebar_views_visible_ids`.
- Aktivieren einer Saved View = Filterzustand aus ihren Regeln + Sortierung, `savedView = id`.
- Wird der Filter danach verändert: "modifiziert" anzeigen; Speichern = PATCH der Saved View mit
  neuen Regeln (für das erkannte Backend kodiert!) und Sortierung; "Speichern als" = POST.
- Berechtigung zum Ändern: `change_savedview` und Objekt-`canChange` bzw. `user_can_change`.
- Saved Views können **offline behalten** werden (alle Mitglieder + Dateien).
- Virtuelle Ansicht "Offline behalten" (keine Server-Saved-View): zeigt lokal markierte Dokumente.

---

## 8. Deep-Link-Filter
Die Deep-Link-Parameter `tags`, `tag_mode`, `correspondent`, `document_type`, `storage_path`,
`owner`, `search`, `search_mode`, `asn*`, `date_*`, `sort_*` werden auf denselben Filterzustand
abgebildet – Details in [05-integrationen.md §2](05-integrationen.md#2-deep-links-x-paperless).
