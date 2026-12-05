# Disaster Mesh Network — Backend API Contract

**Owner:** Person 3 (Backend)
**Status:** Frozen for integration
**Version:** 1.0
**Applies to:** Person 1 (`CloudSync.java`), Person 2 (`Message.java`, `MessageStore.java`), Person 4 (`dashboard/src/api.js`)

This document is the single source of truth for the boundary between the Android app,
the merge/database layer and the coordinator dashboard. Any change here is a team decision,
not a local one.

---

## 1. Message object

The canonical wire format. It is byte-for-byte the shape produced by Gson for
`com.disastermesh.meshapp.Message` and the shape consumed by the React dashboard.

```json
{
  "id": "0f8c1a2e-3b4d-4c5e-8f90-1a2b3c4d5e6f",
  "type": "NEED",
  "urgency": 5,
  "description": "Injured people trapped inside a building",
  "latitude": 18.5204,
  "longitude": 73.8567,
  "timestamp": 1790000000000,
  "originDeviceId": "device_A",
  "status": "OPEN"
}
```

| Field | JSON type | Java type | SQL column | Null? | Rule |
|---|---|---|---|---|---|
| `id` | string | `String` | `id TEXT` | no | non-empty, ≤ 128 chars, globally unique per report, created once on the phone and never rewritten |
| `type` | string | `String` | `type TEXT` | no | exactly `NEED` or `RESOURCE` (case sensitive) |
| `urgency` | integer | `int` | `urgency INTEGER` | no | integer 1–5; 5 = most critical |
| `description` | string | `String` | `description TEXT` | no (API) | 1–2000 chars. Person 2's `pickTie` treats `null` as `""`; the API rejects `null` so the tie-break stays well defined |
| `latitude` | number | `double` | `latitude DOUBLE PRECISION` | no (API) | finite, −90 … 90 |
| `longitude` | number | `double` | `longitude DOUBLE PRECISION` | no (API) | finite, −180 … 180 |
| `timestamp` | integer | `long` | `timestamp BIGINT` | no | Unix epoch **milliseconds** (`System.currentTimeMillis()`), integer, ≥ 0, ≤ `Number.MAX_SAFE_INTEGER` (9007199254740991) |
| `originDeviceId` | string | `String` | `origin_device_id TEXT` | no (API) | 1–200 chars, the device that created the report (`Build.MODEL` today) |
| `status` | string | `String` | `status TEXT` | no | exactly `OPEN` or `RESOLVED` |

Notes:

- **Units.** `timestamp` is milliseconds, not seconds and not an ISO string. The database column is
  `BIGINT`; Node reads it back with `Number(...)` because 13-digit millisecond values stay inside
  JavaScript's safe-integer range. The API rejects timestamps outside that range instead of silently
  losing precision.
- **camelCase vs snake_case.** JSON is camelCase everywhere. SQL is snake_case (`origin_device_id`).
  Translation happens only in `backend/src/mapping.js`. Person 4 must never rename fields and no one
  else should see `origin_device_id` on the wire.
- **Unknown fields** in the request body are ignored (forward compatibility for future fields such as a
  hop count). Unknown *values* for the fields above are rejected.
- The SQL columns for `description`, `latitude`, `longitude` and `origin_device_id` remain nullable to
  preserve the schema supplied in Person 3's brief; the API never writes `NULL` into them.

---

## 2. Endpoints

Base URL locally: `http://localhost:3000` · from a phone: `http://<laptop-LAN-IPv4>:3000/`

| # | Method | Path | Used by | Purpose |
|---|---|---|---|---|
| 1 | GET | `/` | Person 1 (LAN check), humans | Health string |
| 2 | POST | `/api/messages` | curl / Postman / debugging | Insert or merge one message |
| 3 | POST | `/api/sync` | Person 1 `CloudSync.java` | Bulk upload of local reports |
| 4 | GET | `/api/messages` | Person 4 dashboard | Retrieve reports, optional filters |

No other routes are implemented. There is no authentication (see §8).

### 2.1 `GET /`

Response `200`, plain text:

```
Mesh backend running
```

### 2.2 `POST /api/messages`

Request: one Message object.

Response `200`:

```json
{ "success": true }
```

The response does not reveal whether the record was inserted, updated or ignored — the operation always
succeeds from the phone's point of view. Idempotent.

### 2.3 `POST /api/sync`

Request:

```json
{ "messages": [ { "...": "Message" } ] }
```

Response `200`:

```json
{ "success": true, "count": 1, "upserted": 1 }
```

| Field | Meaning |
|---|---|
| `success` | always `true` on 200 |
| `count` | number of messages **received** in the request (`messages.length`) |
| `upserted` | number of messages that actually **inserted or changed a row** after merging |

`upserted` is not `count`: re-sending an identical message, or an older message that loses the merge,
increments `count` but not `upserted`. `{}` / `{"messages": []}` is valid and returns
`{ "success": true, "count": 0, "upserted": 0 }`.

Person 1's `SyncResponse` only declares `success` and `count`; both are always present. `upserted` is
additive and safe for Gson to ignore.

**Atomicity.** The whole batch runs in one PostgreSQL transaction. If any member is invalid or a
statement fails, nothing is committed and the request fails. A batch is never partially applied.

**Duplicate ids inside one batch** are processed in id order through the same merge comparator, so the
final row is the merge winner and there is never more than one row per id.

### 2.4 `GET /api/messages`

Response `200`: a **top-level JSON array** (never an object, never wrapped in `data`/`messages`).

```json
[
  {
    "id": "msg_001",
    "type": "NEED",
    "urgency": 5,
    "description": "Injured people near the school",
    "latitude": 18.5204,
    "longitude": 73.8567,
    "timestamp": 1790000000000,
    "originDeviceId": "device_A",
    "status": "OPEN"
  }
]
```

Empty database → `[]` (still an array).

Query parameters (all optional, combined with AND):

| Parameter | Values | SQL effect |
|---|---|---|
| `status` | `OPEN` \| `RESOLVED` | `status = $n` |
| `urgency` | integer 1–5 | `urgency >= $n` — a **minimum threshold**, not equality |

Ordering: `ORDER BY urgency DESC, timestamp DESC, id ASC`.

`?urgency=4` returns urgency 4 **and** 5. `?status=OPEN&urgency=4` returns open reports at urgency 4 or 5.
Repeated or malformed values (`?status=open`, `?urgency=abc`, `?urgency=7`, `?status=OPEN&status=RESOLVED`)
are a `400`, never silently ignored.

### 2.5 `PATCH /api/messages/:id`

The dashboard's dispatch / close action. Only `status` is writable: it is the one field the console
owns that the mesh contract already carries, so an operator action can never overwrite a fresher
description, location or urgency reported by a phone.

```json
{ "status": "RESOLVED" }
```

Response `200`: `{ "success": true, "message": { ...the updated nine-field report } }`

| Case | Response |
|---|---|
| `status` is `OPEN` or `RESOLVED` and the id exists | `200`, row updated |
| any other status (`DISPATCHED`, `RESCUED`, `open`, missing) | `400`, nothing written |
| unknown id | `404`, no row created |

The dashboard's own states collapse onto this contract before the request: `DISPATCHED` and
`ON SCENE` are sent as `OPEN`, `RESCUED` as `RESOLVED`. Which unit was assigned is console-only
state and is not persisted; a page reload loses it.

---

## 3. Error format

Every non-2xx JSON response:

```json
{ "success": false, "error": "Invalid message" }
```

Batch validation failures may add a list of per-message reasons:

```json
{
  "success": false,
  "error": "Invalid message in batch",
  "details": ["messages[1].urgency must be an integer between 1 and 5"]
}
```

| Condition | Status | Notes |
|---|---:|---|
| Success | 200 | |
| Invalid message / invalid query parameter | 400 | validation, not a crash |
| Missing or non-array `messages` | 400 | |
| Malformed JSON body | 400 | process stays alive |
| Body larger than 2 MB | 413 | `express.json({ limit: '2mb' })` |
| Unknown endpoint | 404 | JSON body, not Express HTML |
| Database failure | 500 | generic message; details only in server logs |

Never returned to a client: SQL text, stack traces, PostgreSQL error codes, credentials.

---

## 4. Merge algorithm (Last-Writer-Wins per `id`)

One row per `id`. On every write the incoming record is compared with the stored record; the winner is
kept. The same comparator (`backend/src/merge.js`) is used by `POST /api/messages` **and** `POST /api/sync`,
and is the only place a merge decision is made.

Rules, in order:

1. **No stored record** → incoming wins (insert).
2. **Higher `timestamp`** → incoming wins.
3. **Lower `timestamp`** → stored record wins; the incoming record is discarded.
4. **Equal `timestamp`:**
   a. `RESOLVED` beats `OPEN` (a resolution is never undone by a simultaneous report).
   b. Same status → the **lexicographically greater `description`** wins
      (`String.compareTo` order, i.e. UTF-16 code units; `null` is treated as `""`).
   c. Same description → deterministic tie-break on the remaining fields, see §5.

Consequences that are explicitly tested:

- An older `OPEN` never overwrites a newer `RESOLVED`.
- An older copy of a message never overwrites a newer one, no matter the arrival order.
- Re-delivering the same message changes nothing (idempotent).
- Arrival order does not affect the final row (commutative / associative), because rules 1–4 form a
  total order over records.

---

## 5. Known discrepancy with Person 2 — resolved tie-break

This is the one place where the supplied Person 3 sample and Person 2's `MessageStore` needed a decision.

Person 3's sample `shouldReplace()` **omitted** Person 2's description tie-break entirely: on equal
timestamps it kept the stored row unless the incoming record was `RESOLVED`. That would make two phones
and the server disagree on equal-timestamp edits. The backend therefore implements Person 2's merge:

| Case | Person 2 `MessageStore.merge` | This backend |
|---|---|---|
| newer ts | incoming | incoming |
| older ts | existing | existing |
| equal ts, incoming RESOLVED / existing OPEN | incoming | incoming |
| equal ts, existing RESOLVED / incoming OPEN | existing | existing |
| equal ts, same status, different description | greater description | greater description |
| equal ts, same status, same description, other fields differ | **incoming always wins** (`compareTo >= 0`) → order-dependent | deterministic winner (below) |

Person 2's `pickTie` uses `compareTo(...) >= 0`, so with identical timestamps, status and description the
*last arrival* wins. That is not commutative: two devices can end up holding different `latitude`,
`urgency` or `originDeviceId` for the same id. The backend closes this gap with a final, total-order
tie-break:

> After timestamp, status and description, compare the remaining fields in this fixed order —
> `originDeviceId`, `type`, `urgency`, `latitude`, `longitude` — and take the record that is
> greater (strings by UTF-16 code-unit order, numbers by numeric order). Records that are equal in every
> field are the same record and no write occurs.

This agrees with Person 2 on every case his four JUnit tests cover, and only adds a deterministic answer
where his implementation is order-dependent. **Action for Person 2:** adopt the same final tie-break in
`pickTie` (compare the remaining fields when descriptions are equal) so phone and server cannot diverge.
Until then the divergence is limited to records that share id, timestamp, status and description but
differ in another field — a case the demo never produces because `id` is a UUID and edits create a new
status change, but one that the backend now resolves the same way every time.

The comparator is exercised by the cross-implementation matrix in
[`test/fixtures/merge-cases.json`](test/fixtures/merge-cases.json), written so the same cases can be
copied into `MessageStoreTest.java`.

---

## 6. Database mapping

`backend/schema.sql`:

```sql
CREATE TABLE IF NOT EXISTS messages (
    id TEXT PRIMARY KEY,
    type TEXT NOT NULL,
    urgency INTEGER NOT NULL,
    description TEXT,
    latitude DOUBLE PRECISION,
    longitude DOUBLE PRECISION,
    timestamp BIGINT NOT NULL,
    origin_device_id TEXT,
    status TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_messages_urgency ON messages (urgency DESC);
CREATE INDEX IF NOT EXISTS idx_messages_status  ON messages (status);
CREATE INDEX IF NOT EXISTS idx_messages_timestamp ON messages (timestamp DESC);
```

The third index supports `ORDER BY timestamp DESC` inside the urgency ordering and the dashboard's
time-ordered reads. No column is renamed and no existing data is dropped; `schema.sql` is idempotent.

`id` is the primary key, so the database itself prevents duplicate reports — the merge service decides
*which version* of a report survives, never *how many* rows exist.

### Concurrency

Merge is not a read-modify-write race. Each message merge runs inside a transaction that first takes a
transaction-scoped advisory lock keyed on the message id
(`pg_advisory_xact_lock(hashtextextended($1, 0))`), then reads the stored row, then writes only if the
incoming record wins. Two simultaneous uploads of the same id are serialised, so the loser can never
overwrite the winner.

Batches are sorted by id before processing so two concurrent batches acquire advisory locks in the same
order and cannot deadlock.

---

## 7. Compatibility summary

| Partner | Contract they rely on | Status |
|---|---|---|
| Person 1 | `POST api/sync`, body `{messages:[Message]}`, response `success` + `count`, base URL ends in `/`, server on `0.0.0.0:3000` | verified with a Gson-shaped HTTP request (§ README) |
| Person 2 | `Message` field names/types, ms timestamps, merge rules above | comparator matches his tests; final tie-break flagged in §5 |
| Person 4 | `GET /api/messages` → array, camelCase keys, numeric lat/lon/urgency, `urgency` = minimum threshold, CORS from `:3001` | verified with dashboard-shaped requests + CORS preflight |

---

## 8. Scope limitations (honest)

Out of scope for this semester project, and not implemented:

- No authentication or authorisation: anyone who can reach port 3000 can read and write reports.
- No encryption: LAN traffic is cleartext HTTP (`usesCleartextTraffic="true"` on Android).
- No rate limiting, no audit log, no per-device identity verification.
- No deletion/expiry; reports accumulate.
- Device clocks are trusted. Clock skew can make an older edit win, or a future timestamp pin a row
  against updates — LWW's known weakness.

The backend must not be described as production-secure. It is a correct, tested LAN service for a demo.
