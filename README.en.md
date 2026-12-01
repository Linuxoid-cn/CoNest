# CoNest

<p align="center">
  <a href="README.md">简体中文</a> · <a href="README.en.md"><b>English</b></a> · <a href="docs/release-notes/1.1.0.md">Release notes</a> · <a href="#client-updates-update-channel-p18">Client updates</a>
</p>

A ledger app for university dorm life: email sign-in → create or join a dorm (6-digit invite code) → log shared expenses (multi-currency, categories, splits, and an **edit-or-void-only, never-delete** rule) → day/week/month/term/year statistics, with roommate and bill changes syncing in seconds.

> **简体中文**: the full Simplified Chinese overview is in **[README.md](README.md)**.

## Screenshots

**Client (Android Studio · Kotlin + Compose + Miuix)**

![CoNest client sources and the Compose UI open in Android Studio](docs/images/android-studio.png)

**Server admin console (Docker container · `http://localhost:8080/`)**

![CoNest server admin console overview: KPI cards, a 14-day expense bar chart, recent audit entries and system info](docs/images/docker-admin.png)

The repository is now three modules — **client + server + shared contracts**:

```
APP/
├── app/                    # Android client (Kotlin + Jetpack Compose + Miuix)
├── server/                 # Server (Kotlin/JVM, JDK HttpServer, zero third-party dependencies)
├── shared/                 # Shared contracts: version-chain hashing, amount/category/split rules (pure Kotlin)
├── docs/                   # API contracts and version-chain specs
├── tools/                  # Roster generation, hash-chain reference implementation
├── ARCHITECTURE.md         # Layering and implementation notes
├── DECISIONS.md            # Technical and business decision records
├── PROJECT.md              # Project state and entry points (read this first in a new session)
├── STRUCTURE.md            # File structure and responsibilities
├── TODO.md                 # TODOs, defects, and technical debt
├── CHANGELOG.md            # Per-milestone changes and acceptance
├── README.md
└── .gitignore
```

- Package name `com.kernixdev.conest` / app name **CoNest**
- Client: Kotlin + Jetpack Compose + [Miuix](https://github.com/compose-miuix-ui/miuix) (HyperOS design language, no Material3)
- The client defaults to a local mock (works fully offline); set `conest.mockApi=false` to switch to `:server`

## What works today

| Capability | Status |
| --- | --- |
| Email sign-up / sign-in (verification code + 60s countdown), token persistence with automatic refresh on 401, sign-out | ✅ P1 |
| Profile: nickname, avatar (gallery picker + local cache + direct-upload ticket) | ✅ P2 |
| Dorm: create (6-digit invite code), join by code, one dorm per user, info page | ✅ P3 |
| School picker: 25,862 middle/high schools + 3,308 colleges built in, grouping/index/search + **province quick filter**, roster updatable online | ✅ P3.5 / P3.6 / P9 |
| Member list + real-time sync (mock timer / real WebSocket) | ✅ P4 |
| Bills: add (amount/currency/category/note/payer/split), newest-first list, pagination, idempotent submit | ✅ P5 / P9 |
| Statistics (day/week/month/**term/year**), bill detail, editing (optimistic locking), version history with hash-chain verification, term settings | ✅ P6 / P9 |
| **Edit / void / undo void** (list "edit · void" badge + change timeline; no commit is ever deleted) | ✅ P9 |
| **Dorm lead**: rename, management mode (transfer / remove members), only the lead can edit or void bills | ✅ P9 |
| Polish / visual consistency (tri-state, load-more at the end of the list, design widgets, dark-mode pass) | ✅ P7 / P8 |
| Server: authentication, dorms, bills (version chain + void/restore), statistics, school roster | ✅ P9 (JDK HttpServer) |
| **Multiple terms** (term CRUD + statistics per term), **invite-code expiry** (minutes/hours/days/months/years/never) | ✅ P10 |
| **Dorm audit log** (append-only on the server, read-only in the client), notice page for removed members | ✅ P10 |
| **Excel bill export** (`.xlsx`, hand-written with zero dependencies), **local notifications** (new bills / roommate changes, with a polling fallback) | ✅ P10 |
| **Remote avatars** (Coil 3), the "edit" badge now has a purple background | ✅ P10 |
| **Dockerized + admin dashboard** (`http://localhost:8080/`, 41 routes, counters and audit) | ✅ P10 |
| **Admin console username/password sign-in** (super admin `CoNest`, password regenerated on every start and never written to disk) + account management + default-avatar delivery + web terminal | ✅ P15–P17 |
| **Repayment = a member submits a request → the fronting member reviews it**: home repayment card (pay / view orders) + repayment page + `GET /settlements/mine` | ✅ P17 |
| **Localization (Simplified Chinese / Traditional Chinese / English)**: switch in one second on the settings page, applied live with no app restart | ✅ P18 |
| **Client update channel**: automatic update check on launch + a polished new-version dialog (forced updates supported) + admin "Client updates" page (upload APK / external link / one-click GitHub build) | ✅ P18 |
| **Settings + About**: basics (language / update channel / check on launch) and About (version / project URL / developer Kernix) | ✅ P18 |
| **GitHub Actions automated builds**: push a tag or trigger manually; builds the APK and attaches it to the Release | ✅ P18 |

## Tech stack

| Item | Version |
| --- | --- |
| Kotlin / AGP / Gradle | 2.4.21 / 9.5.3 / 9.9.2 |
| compileSdk / minSdk / targetSdk | 37.2 / 26 / 37 |
| Compose BOM / Miuix | 2026.11.01 / 0.9.5-rc02 |
| Retrofit / OkHttp / kotlinx.serialization | 3.0.0 / 5.5.1 / 1.13.0 |
| DataStore | 1.3.0 |

Dependency and plugin versions are centralized in `gradle/libs.versions.toml`.

## Quick start

```powershell
$env:JAVA_HOME = "$env:LOCALAPPDATA\android-toolchain\android-studio\jbr"

# Client
.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk

# Pure-JVM unit tests (version-chain vectors / amounts / splits / terms), no emulator needed
.\gradlew.bat :app:testDebugUnitTest

# Shared contract module
.\gradlew.bat :shared:build

# Server (defaults to 127.0.0.1:8080, data written to server/data/)
.\gradlew.bat :server:run
```

Switching between the mock and the real backend (**there is exactly one source for the address**, see [docs/server-address.md](docs/server-address.md)):

```properties
# 1) Machine-private: local.properties (already git-ignored) — moving to another server touches only this line
conest.apiBaseUrl=http://192.168.1.20:8080/api/v1/   # a missing trailing "/" is added automatically
conest.mockApi=false

# 2) Committed factory default: gradle.properties (used only when the file above omits it)
conest.apiBaseUrl=http://127.0.0.1:8080/api/v1/
```

Mock conventions: the verification code is always `123456`, any valid email can sign in, and `error@conest.local` reproduces "wrong email or password".
For the server's endpoints, data directory, and smoke-test notes, see [`server/README.md`](server/README.md).

## Deploying the server (Docker)

Full steps, backup/restore, upgrades, and troubleshooting live in **[docs/server-deploy.md](docs/server-deploy.md)**. The shortest path:

```bash
cd server
docker compose up -d --build     # first build takes ~3–5 min (gradle runs inside the container)
docker compose ps                # wait for (healthy)
# Admin console: http://localhost:8080/  initial super admin CoNest, password in the startup log:
docker logs conest-server 2>&1 | grep -A5 初始超级管理员
docker compose down              # data lives in the conest-data volume, so nothing is lost
```

- The image can also be built by hand: `docker build -f server/Dockerfile -t conest-server .` (**the build context must be the repository root**).
- The server listens on `0.0.0.0:8080`, writes to `/data` inside the container (named volume `conest-data`), and health checks hit the public endpoint `GET /api/v1/health`.
- **The initial `CoNest` super admin password is regenerated on every start and printed only in the container log** (never persisted, cannot be deleted, cannot be changed);
  if you lose it, run `docker restart conest-server` and read the new line. For a persistent account with a stable password, sign in and create one under "Account management".
- The console at `/` and `/api/v1/admin/**` require username/password sign-in (8-hour in-memory session + HttpOnly cookie);
  `CONEST_ADMIN_TOKEN` in `server/.env` is an operations bypass (header `X-Admin-Token`) and is best kept on the server only.
- Pointing the client at a local server: set `conest.mockApi=false` and `conest.apiBaseUrl=http://<host-LAN-IP>:8080/api/v1/` in `local.properties` (same path for emulator and physical device).

## Client updates (update channel, P18)

One complete update chain from client to server:

```
Admin console "Client updates" registers a version → (upload APK or provide an external link) → publish
        ↓
Client sends GET /api/v1/app/update?channel=stable&versionCode=N on launch
        ↓
Local versionCode is lower → update card appears (forced updates offer no "Later")
        ↓
Tap "Update now" → system browser downloads the APK → in-place install (data untouched)
```

- **Channels**: `stable` / `beta`, chosen by the user on the settings page; the server serves one latest version per channel.
- **Bilingual release notes**: each version stores Chinese + English notes, and the client shows the one matching its current language (falling back to Chinese when English is missing).
- **Three ways to publish** (all on the same admin page):
  1. **Upload APK**: drag or pick a file, raw bytes streamed straight through (≤200 MB, server computes sha256); the link looks like
     `http://<host>/api/v1/app/download/<releaseId>.apk`;
  2. **External link**: paste a GitHub Release or CDN direct link and the client downloads from there;
  3. **One-click GitHub build**: the server triggers
     [`.github/workflows/android-release.yml`](.github/workflows/android-release.yml) via `workflow_dispatch`,
     then grab the APK from Actions and register it in the console (or let it publish a Release automatically).
- **Forced updates**: tick "force update" on a single version, or set a "minimum supported versionCode" as a global fallback.
- **Master switch**: when off, `GET /app/update` returns `enabled=false` and the client shows no prompt at all.

## Release & CI (GitHub Actions)

| Trigger | What it does |
| --- | --- |
| Push a `v*` tag (`git tag v1.1.0 && git push origin v1.1.0`) | Runs unit tests → builds the release APK → uploads the artifact → **creates a GitHub Release with the APK attached** |
| Manual "Run workflow" on the Actions page | Same as above; can override the version name, pick a channel, and choose whether to publish a Release |
| "Build now" in the server admin console | `workflow_dispatch` with `version_name` / `channel` inputs |

- Artifact naming: `CoNest-<versionName>-<versionCode>.apk`; once the build finishes you can drag it straight into "Client updates" in the console.
- Signing: with a keystore configured (`conest.keystore.*` in `local.properties`, or the `CONEST_KEYSTORE_*` environment variables) the release build is properly signed;
  without one, release builds fall back to the debug signature, so the pipeline can always produce an **installable** APK.
- There is exactly one source of truth for the version: `versionCode` / `versionName` in `app/build.gradle.kts` (currently `2` / `1.1.0`).
- Release notes for the latest version are in [`docs/release-notes/1.1.0.md`](docs/release-notes/1.1.0.md) (Chinese and English).

## Admin console

`http://localhost:8080/` (plain HTML/CSS/JS, no CDN, bundled into the jar):

- Visuals: Apple HIG + Linear-style design tokens (**cloud-gray canvas + pure-white cards + indigo accent**, red only for danger, green only for healthy; 18px card radius, glass sidebar and top bar, heavy shadows only on overlays), with **light + dark** following the system automatically and switchable by hand.
- Pages: overview (KPIs + 14-day bar chart + recent audit + system card) / dorms and users / bill audit / dorm audit / email system / API lab (grouped by module, GET responses previewable) / **school roster (row-by-row list + search + pagination)** / system status / terminal.
- Read-mostly: `/api/v1/admin/*` is query-driven, and every write (edit bill / void / create account / rename / terminal command) lands in `admin_audit.json`.

## Documentation map

| File | Contents |
| --- | --- |
| [`PROJECT.md`](PROJECT.md) | **Project state and entry point** (read this first in a new session) |
| [`ARCHITECTURE.md`](ARCHITECTURE.md) | Layering, API layer, tokens, real-time, roster, build pitfalls |
| [`STRUCTURE.md`](STRUCTURE.md) | File structure and the responsibility of every file |
| [`DECISIONS.md`](DECISIONS.md) | Technical decision records (including settled business rules) |
| [`TODO.md`](TODO.md) | TODOs, known defects, technical debt |
| [`CHANGELOG.md`](CHANGELOG.md) | Per-milestone changes and acceptance records |
| [`docs/api.md`](docs/api.md) | v1 API contract (response envelope / error codes / auth / dorms / terms / bills / WS / schools / **client updates**) |
| [`docs/release-notes/1.1.0.md`](docs/release-notes/1.1.0.md) | **1.1.0 release notes (bilingual: Chinese + English)** |
| [`README.md`](README.md) | **Full Simplified Chinese overview** |
| [`docs/server-deploy.md`](docs/server-deploy.md) | **Server Docker deployment**: build / start / super admin password / volume backup / upgrade / troubleshooting |
| [`docs/expense-versions.md`](docs/expense-versions.md) | Bill commit and hash-chain specification |

## Fonts

MiSans (Xiaomi's free official font) is subsetted to common GB2312 characters + ASCII, roughly 1.6 MB per weight, and lives in `app/src/main/res/font/`.
License: MiSans font intellectual property license agreement (https://hyperos.mi.com/font/ ).
