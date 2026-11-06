# Disaster Mesh Network — Backend (Person 3)

Express + PostgreSQL service that stores emergency reports uploaded by the Android app
when any mesh node finds internet, merges them with the same Last-Writer-Wins rule the
phones use, and serves them to the coordinator dashboard.

```text
Android (Person 1) --POST /api/sync-->  Express + merge  --SQL-->  PostgreSQL
React dashboard (Person 4) --GET /api/messages-->  Express  <--SQL--  PostgreSQL
```

The full wire contract lives in **[API_CONTRACT.md](API_CONTRACT.md)** — read that first.
Integration checklists for Person 1 and Person 4 are in
**[INTEGRATION_HANDOFF.md](INTEGRATION_HANDOFF.md)**.

---

## 1. Tech stack

| Piece | Choice | Why |
|---|---|---|
| Runtime | Node.js 20+ (tested on 24) | same language as the dashboard tooling, no extra runtime |
| HTTP | Express 4 | smallest thing that satisfies the four endpoints |
| Database | PostgreSQL 13+ (tested on 16.4) | transactions + advisory locks + real SQL |
| Driver | `pg` with a connection pool | parameterised queries, BIGINT handling |
| Config | `dotenv` | credentials out of source |
| CORS | `cors` | dashboard runs on `:3001`, API on `:3000` |
| Tests | `node:test` + `supertest` + real PostgreSQL | no test framework dependency, no mocked SQL |

No authentication, no ORM, no cache, no message queue, no WebSockets. Those are
deliberate scope cuts for a semester project (see §10).

## 2. Layout

```text
backend/
├── index.js                  server entry point (0.0.0.0, graceful shutdown)
├── app.js                    Express app factory + centralized error handler
├── schema.sql                idempotent table, indexes, CHECK constraints
├── package.json
├── .env.example              committed template
├── .env                      local secrets (git-ignored)
├── API_CONTRACT.md           frozen shared contract
├── INTEGRATION_HANDOFF.md    Person 1 / Person 4 checklists
├── REPORT_SECTION.md         academic report section
├── scripts/
│   ├── create-databases.js   creates meshdb + meshdb_test
│   └── apply-schema.js       applies schema.sql
├── src/
│   ├── db.js                 pool, env config, error handling
│   ├── merge.js              pure LWW comparator (no I/O)
│   ├── validation.js         message / sync body / query validation
│   ├── mapping.js            camelCase <-> snake_case, timestamp safety
│   ├── logger.js             count-only logging, silent under test
│   ├── routes/messages.js    the four endpoints
│   └── services/messageService.js  merge transactions, reads
└── test/
    ├── merge.test.js         comparator unit tests + merge matrix
    ├── validation.test.js    field-level validation
    ├── mapping.test.js       JSON <-> SQL + timestamp precision
    ├── messages.api.test.js  single-message API + filters + errors + CORS
    ├── sync.api.test.js      bulk sync, atomicity, idempotence, concurrency
    ├── helpers/testDb.js     isolated meshdb_test helper
    └── fixtures/             shared message + merge-matrix fixtures
```

`app.js` exports a factory and never calls `listen`, so tests can import the app
without starting a server or opening a second port.

## 3. Prerequisites

- Node.js 20 or newer (`node --version`)
- PostgreSQL running locally (service, installer, or Docker)
- `psql` on PATH for the manual checks (optional — the npm scripts use `pg` directly)

## 4. Database setup

```bash
# 1. create both databases (idempotent)
cd backend
npm install
npm run db:create            # meshdb and meshdb_test

# 2. apply the schema (idempotent: CREATE TABLE/INDEX IF NOT EXISTS)
npm run db:schema            # to meshdb
node scripts/apply-schema.js meshdb_test
```

Manual equivalent in pgAdmin or psql:

```sql
CREATE DATABASE meshdb;
CREATE DATABASE meshdb_test;
-- then, connected to meshdb, run schema.sql
```

If your PostgreSQL requires a password, set `PGPASSWORD` in `backend/.env` first;
`npm run db:create` reads the same environment variables as the server.

## 5. Environment configuration

```bash
cp .env.example .env         # then edit PGPASSWORD
```

| Variable | Default | Meaning |
|---|---|---|
| `PGUSER` | `postgres` | database user |
| `PGHOST` | `localhost` | database host |
| `PGDATABASE` | `meshdb` | development database |
| `PGPASSWORD` | *(empty)* | database password — never committed |
| `PGPORT` | `5432` | database port |
| `PORT` | `3000` | HTTP port (invalid values fall back to 3000) |
| `TEST_PGDATABASE` | `meshdb_test` | test database; **must end in `_test`** |
| `PGPOOL_MAX` | `10` | pool size |

`backend/.env` is git-ignored by both the root and the backend `.gitignore`.
Commit only `.env.example`.

## 6. Start the server

```bash
npm start
```

Expected output:

```text
Server running on port 3000
Listening on 0.0.0.0:3000 (LAN phones: http://<laptop-IPv4>:3000/)
Database: meshdb@localhost
[DB] connection OK
```

`0.0.0.0` is required: a phone cannot reach `localhost` on your laptop.

## 7. Endpoints

| Method | Path | Purpose | Success |
|---|---|---|---|
| GET | `/` | health string | `200 Mesh backend running` |
| POST | `/api/messages` | insert or merge one report | `200 {"success":true}` |
| POST | `/api/sync` | bulk upload from Android | `200 {"success":true,"count":N,"upserted":M}` |
| GET | `/api/messages` | dashboard read | `200 [ ...messages ]` |

Filters on GET: `?status=OPEN|RESOLVED`, `?urgency=1..5` (**minimum**, `urgency >= n`),
combined with `&`. Order: `urgency DESC, timestamp DESC, id ASC`.

### Examples (Windows PowerShell uses `curl.exe`)

```powershell
curl.exe http://localhost:3000/

curl.exe -X POST http://localhost:3000/api/messages -H "Content-Type: application/json" -d "{\"id\":\"test1\",\"type\":\"NEED\",\"urgency\":5,\"description\":\"Medical emergency\",\"latitude\":18.5204,\"longitude\":73.8567,\"timestamp\":1790000000000,\"originDeviceId\":\"device_A\",\"status\":\"OPEN\"}"

curl.exe -X POST http://localhost:3000/api/sync -H "Content-Type: application/json" -d "{\"messages\":[]}"

curl.exe http://localhost:3000/api/messages
curl.exe "http://localhost:3000/api/messages?status=OPEN"
curl.exe "http://localhost:3000/api/messages?urgency=4"
curl.exe "http://localhost:3000/api/messages?status=OPEN&urgency=4"
```

Bash / Git Bash:

```bash
curl -sS http://localhost:3000/api/messages
curl -sS -X POST http://localhost:3000/api/messages \
  -H 'Content-Type: application/json' \
  -d '{"id":"test1","type":"NEED","urgency":5,"description":"Medical emergency","latitude":18.5204,"longitude":73.8567,"timestamp":1790000000000,"originDeviceId":"device_A","status":"OPEN"}'
```

### Errors

```json
{ "success": false, "error": "Invalid message", "details": ["message.urgency must be an integer between 1 and 5"] }
```

| Status | When |
|---:|---|
| 400 | invalid message, invalid query parameter, malformed JSON, missing `messages` array |
| 413 | body over 2 MB |
| 404 | unknown endpoint (JSON, not HTML) |
| 500 | database failure — details only in the server log |

## 8. Merge rule

For one `id`: higher `timestamp` wins; on equal timestamps `RESOLVED` beats `OPEN`, then the
greater `description`, then a deterministic total order over the remaining fields. An older
`OPEN` can never override a newer `RESOLVED`, and re-uploading identical reports writes nothing.
The comparator is `src/merge.js` and is the only merge implementation in the backend — both POST
endpoints use it. Details and the Person 2 comparison: [API_CONTRACT.md §4–5](API_CONTRACT.md).

### Why concurrent uploads are safe

Each merge runs in a transaction that takes a transaction-scoped advisory lock keyed on the
message id (`pg_advisory_xact_lock(hashtextextended(id, 0))`), reads the current row, applies the
comparator, and writes only if the incoming record wins. Two simultaneous syncs of the same id are
serialised, so the older record cannot overwrite the newer one. Batches are sorted by id before
locking so two concurrent batches cannot deadlock. `test/sync.api.test.js` exercises both cases.

## 9. Tests

```bash
npm test               # everything: unit + API integration
npm run test:unit      # merge, validation, mapping (no database needed)
npm run test:integration
```

Integration tests use a **real** PostgreSQL database (`meshdb_test`, or `TEST_PGDATABASE`), never a
mock and never `meshdb`. The helper applies `schema.sql` and truncates between tests. If the test
database is missing the suite fails with setup instructions instead of silently skipping — a skip
would hide a broken build. The helper refuses any database name that does not end in `_test`.

Current result on this branch: **99 tests, 99 pass, 0 fail** (34 merge, 23 validation/mapping,
42 API/sync integration).

Coverage highlights:

- merge matrix (13 cases) incl. Person 2's four JUnit scenarios, commutativity, idempotence,
  associativity, order independence
- every contract field's boundaries and invalid values
- filters, ordering, 400/404/413 paths, malformed JSON keeps the process alive
- batch atomic rollback, duplicate ids, repeated sync (`upserted: 0`), concurrent same-id races,
  concurrent batches with reversed id order (deadlock check)
- camelCase output keys and snake_case storage, millisecond timestamp precision

## 10. LAN access from a phone

1. Phone and laptop on the same Wi-Fi/hotspot.
2. Find the laptop IPv4: `ipconfig` → "Wireless LAN adapter Wi-Fi" → IPv4 Address.
3. Allow Node.js through Windows Defender Firewall (private networks) or open TCP 3000.
4. From the phone browser open `http://<laptop-IPv4>:3000/` — you must see
   `Mesh backend running`.
5. Person 1 sets `BASE_URL = "http://<laptop-IPv4>:3000/"` (**trailing slash**).

Campus Wi-Fi often isolates clients; a phone hotspot from the laptop is the reliable fallback.

## 11. Optional deployment (Render / Railway)

1. Push this branch; merge to `main` when reviewed.
2. New Web Service → root directory `backend`, build `npm install`, start `npm start`.
3. Add a managed PostgreSQL instance; set `PGHOST`, `PGDATABASE`, `PGUSER`, `PGPASSWORD`,
   `PGPORT` from its dashboard (do not commit them).
4. Run `schema.sql` against the hosted database once.
5. Check `https://<service>/` and `https://<service>/api/messages`.
6. Give the URL to Person 1 (`BASE_URL`) and Person 4 (`API_BASE`).

Free tiers sleep. **Always keep the local backend as the demo fallback** and start it 5 minutes
before presenting.

## 12. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| `ECONNREFUSED 127.0.0.1:5432` | PostgreSQL not running, or wrong `PGPORT` |
| `password authentication failed` | wrong `PGPASSWORD`; re-check `backend/.env` |
| `database "meshdb" does not exist` | run `npm run db:create` |
| `relation "messages" does not exist` | run `npm run db:schema` |
| Tests fail with setup instructions | start PostgreSQL and run `npm run db:create` |
| `Refusing to run destructive tests against ...` | `TEST_PGDATABASE` must end in `_test` |
| `EADDRINUSE :3000` | another backend is running: stop it or set `PORT` |
| Phone cannot reach the API | wrong IP, different network, or firewall blocking Node |
| Phone gets `CLEARTEXT communication not permitted` | Person 1 must set `android:usesCleartextTraffic="true"` |
| Dashboard shows `originDeviceId: undefined` | an old build is returning `origin_device_id`; use this backend's `toJson` |
| GPS/report appears at the wrong place | phone sent swapped latitude/longitude; API range-checks both |

## 13. Known limitations (honest)

- **No authentication or authorization.** Anyone who can reach port 3000 can read or write reports.
- **No encryption.** LAN traffic is cleartext HTTP; TLS only exists if deployed behind HTTPS.
- **No rate limiting or audit trail.**
- **No deletion/expiry** — reports accumulate.
- **Clocks are trusted.** LWW relies on device time; a phone with a wrong clock can win or lose
  incorrectly, and a far-future timestamp would pin a report. Demonstration guidance: enable
  automatic date/time on all phones.
- The merge is LWW per id, not a general CRDT with vector clocks; concurrent edits to different
  fields of the same report are not merged field-by-field.

This service is suitable for a classroom LAN demonstration, not for real emergency operations.
