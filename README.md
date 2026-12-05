# Disaster Mesh Network

Offline-first disaster reporting: Android phones relay reports phone-to-phone over
Nearby, sync them to a PostgreSQL-backed Express API when a laptop is reachable,
and an operations console shows the incidents on a live map.

```
app/                Android client (Person 1 mesh transport + Person 2 Room/algorithms)
backend/            Express + PostgreSQL API (Person 3)
dashboard/          Ops Console map dashboard (Person 4)
docs/               Integration notes and test log
```

All four parts share one contract: the nine-field report described in
`backend/API_CONTRACT.md` and `docs/integration-notes.md`. The merge winner is
decided by the same rule on the phone and on the server, so a report converges to
the same value however it travels.

## Run order

Start the backend first: the phones and the console both need it, and the console
falls back to demo data (silently) when it is unreachable.

### 1. PostgreSQL + API

```bash
cd backend
npm install
cp .env.example .env          # set PGUSER / PGPASSWORD / PGHOST / PGPORT
npm run db:create             # creates meshdb and meshdb_test
npm run db:schema             # applies schema.sql (safe to re-run)
npm start                     # http://<laptop-IPv4>:3000
```

Check it:

```bash
curl http://localhost:3000/                     # Mesh backend running
curl http://localhost:3000/api/messages         # []
```

### 2. Android app

Set the laptop's LAN IPv4 in `CloudSync.DEFAULT_BASE_URL`
(`app/src/main/java/com/disastermesh/meshapp/CloudSync.java`), then build and
install the **same** APK on every phone:

```bash
./gradlew :app:assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

Phones must be on the same Wi-Fi and must use the LAN IP — `localhost` on a phone
is the phone. Cleartext HTTP is already allowed for the demo.

### 3. Dashboard

```bash
cd dashboard
npm install
npm start                     # http://localhost:3001
```

The console reads `http://<page-host>:3000/api/messages` and writes status with
`PATCH /api/messages/:id`. Both are editable under the API configuration drawer.

## What each part owns

| Part | Owns |
|---|---|
| Android | Report creation, urgency scoring, Room storage, Nearby relay, backend upload |
| Backend | Validation, merge, idempotent upsert, read path, status write |
| Dashboard | Map, dispatch, operator status, incident feed |

## Verification status

Compiled and unit-tested: Android (`assembleDebug`, 35 tests), backend merge /
validation / mapping suites. Not yet run end to end: phone-to-phone relay, upload
to PostgreSQL and the dashboard against a live API. See
`docs/integration-notes.md` for the open items and
`docs/test-log.md` for what was actually executed.
