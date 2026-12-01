<div align="center">

# 📄 Paper Droid

**A native Android client for [Paperless-ngx](https://docs.paperless-ngx.com/)**

[![Build APK](https://github.com/danzelgeb/paper-droid/actions/workflows/build.yml/badge.svg)](https://github.com/danzelgeb/paper-droid/actions/workflows/build.yml)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)

Browse, view, edit, scan and upload your documents – right from your phone.

![Latest Release](https://git.danzel.dev/danzel/paper-droid/releases)
![Latest Development Build](https://git.danzel.dev/danzel/paper-droid/actions?workflow=build.yml&actor=0&status=0)
</div>

> [!NOTE]
> Paper Droid is in an early stage of development (v0.1.0). See [`STATUS.md`](STATUS.md) for the detailed progress (in German).

## ✨ Features

- 🔐 **Login & multiple servers** – password (with TOTP), API token, OIDC/SSO, custom headers and mTLS client certificates; any number of servers with quick switching
- 📚 **Document list** – thumbnails, infinite scroll, saved views, full-text search and every filter (tags, correspondent, document type, date, custom fields …), swipe actions
- 📖 **Document details** – built-in PDF viewer with zoom and search, edit all metadata including custom fields, notes, share links, duplicates
- 📤 **Upload** – document scanner (ML Kit), files, photos or share from other apps; task tracking with alerts for failures and duplicates
- 🔎 **ASN barcode scanner** – point the camera at the label to open the document
- 🗂️ **Master data** – manage tags, correspondents, document types, storage paths and saved views; trash
- 🔒 **App lock** with biometrics or device PIN
- ⚡ **Offline & sync** – background sync of all servers; offline modes *Recently viewed* or *Whole library* (all lists, notes, full texts and archive PDFs); keep single documents or saved views offline
- 🖨️ **Network scanner** – scan directly from AirScan/eSCL scanners on your network
- 📱 **Tablet layout** – two-pane view from 840 dp
- 🔗 **Automation** – deep links (`x-paperless://v1/…`) and upload via intent (e.g. from Tasker)
- 🌍 **Languages** – English and German; on Android 13+ selectable per app in the system settings
- 🪵 **Logs** – view, filter and export app logs (hosts and tokens are masked)

## 📥 Installation

Prebuilt APKs are available under [**Releases**](https://github.com/danzelgeb/paper-droid/releases). Every build on `main` also stores a debug APK as an artifact in [Actions](https://github.com/danzelgeb/paper-droid/actions).

**Requirements:** Android 8.0 (API 26) or newer and a reachable Paperless-ngx server.

## 🛠️ Building

You need JDK 17 and the Android SDK.

```sh
git clone https://github.com/danzelgeb/paper-droid.git
cd paper-droid
./gradlew :app:assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk
```

<details>
<summary><b>Signed release APK</b></summary>

Set these as Gradle properties (`~/.gradle/gradle.properties`) or environment variables:

| Variable | Meaning |
|---|---|
| `PAPERDROID_STORE_FILE` | path to the keystore |
| `PAPERDROID_STORE_PASSWORD` | keystore password |
| `PAPERDROID_KEY_ALIAS` | key alias |
| `PAPERDROID_KEY_PASSWORD` | key password |

```sh
./gradlew :app:assembleRelease
```

Without them the APK is unsigned. In CI the keystore is passed base64-encoded via the `PAPERDROID_KEYSTORE_BASE64` secret; pushing a `v*` tag publishes a GitHub release automatically.

</details>

<details>
<summary><b>Tests</b></summary>

```sh
./gradlew test
```

Integration test against a real Paperless-ngx server:

```sh
PAPERLESS_IT_URL=http://localhost:18000 PAPERLESS_IT_TOKEN=<token> \
  ./gradlew :core:network:test --tests '*LiveServerIT*'
```

</details>

## 🤖 Automation

### Deep links

```
x-paperless://v1/document/<id>
x-paperless://v1/scan
x-paperless://v1/set_filter?tags=1,2&correspondent=3
x-paperless://v1/clear_filter
```

Add `server=<host>` to pick the target server.

### Upload via intent

Action `dev.danzel.paperdroid.action.UPLOAD` uploads a file without any UI. **Disabled by default**; turn it on in *Settings*.

| Extra | Description |
|---|---|
| `data` / `EXTRA_STREAM` | the file |
| `server` | server ID, host or `user@host` |
| `title` | document title |
| `document_type`, `correspondent` | ID or name |
| `tags` | IDs or names, comma-separated |

Result: `RESULT_OK` with `task_id`, or `RESULT_CANCELED` with `error` (always English, so automations can match it).

## 🩺 Troubleshooting

### Minimum permissions

The Paperless user needs at least **UI Settings: View**. From Paperless 3.5 on, **App Config: View** is recommended too – without it the ASN barcode prefix is unknown. Missing permissions for tags, correspondents etc. only hide those features.

### Certificates and mTLS

- Self-signed server certificates must be installed in the Android certificate store (*Settings → Security → Encryption & credentials → Install a certificate → CA certificate*). The app never ignores certificate errors.
- Client certificates (mTLS) can be imported as PKCS#12 (`.p12`) or picked from the Android certificate store. Older OpenSSL versions need `openssl pkcs12 -export -legacy` for files Android can read.

### Local network and VPN

- “Server not found” or “Connection refused” on a local address usually means the phone is not on the same network – or a VPN (e.g. Tailscale) is not connected yet. Failed loads retry automatically when the VPN comes up.
- Network scanners must be on the same network as the phone and support AirScan (eSCL).

### Supported versions

Paperless-ngx **1.14.1 or newer** (API version 3 to 10). Newer servers are detected automatically; an “unsupported version” error means the server's API is older or newer than the app can speak.

## 🏗️ Architecture

```
:app            Compose UI (Material 3), navigation, DI container, WorkManager sync, eSCL scanner
 └─ :core:data      Room cache, sync engine, encrypted storage, sessions, file cache, logs
     └─ :core:network   OkHttp API client, auth (token, CSRF, OIDC/PKCE)
         └─ :core:model     domain models, filter logic, deep-link parser
```

**Stack:** Kotlin · Jetpack Compose · Room · WorkManager · OkHttp · kotlinx.serialization · Coil · CameraX · ML Kit

The functional specification lives in [`spec/`](spec/).

## 🙏 Acknowledgements

Paper Droid is based on the specification of [Swift Paperless](https://github.com/paulgessinger/swift-paperless). It is an unofficial client and not affiliated with the Paperless-ngx project.
