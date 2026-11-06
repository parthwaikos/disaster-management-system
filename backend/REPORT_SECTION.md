# Opportunistic Sync API and PostgreSQL Merge Store

*Person 3 report section — backend lead. All numbers below come from this branch; nothing here
describes code that does not exist.*

---

## 1. Why does an offline-first mesh need a server at all?

The mesh itself is serverless: phones exchange reports over Nearby Connections while there is no
infrastructure. That is exactly what makes a backend necessary rather than redundant.

1. **A coordinator cannot see the mesh.** A phone only knows what reached it. A map of all reports in
   an affected area requires one place where every report eventually lands.
2. **Opportunistic upload.** Any device that briefly gains Wi-Fi can dump everything it holds. The
   upload must be safe from an unreliable phone network: repeated, out of order, partial.
3. **Convergence across disconnected islands.** Two clusters may both edit the same report while
   disconnected. When both finally upload, the server must pick the same winner the phones would, or
   the coordinator sees a different state from the phones.
4. **Persistence beyond the battery.** Phones die, get lost, or are wiped. PostgreSQL keeps the
   reports the coordinator saw.

The backend is therefore a **convergence point and archive**, not the source of truth: it applies the
same LWW rule as the phones and stores the result.

## 2. Architecture

```text
    Android A ─┐
    Android B ─┼─ Nearby Connections (Person 1)  →  Room + LWW merge (Person 2)
    Android C ─┘                                        │
                                                        │ POST /api/sync  (Retrofit, JSON)
                                                        ▼
                                            ┌───────────────────────┐
                                            │ Express (Node.js)     │
                                            │  validation           │
                                            │  LWW comparator       │
                                            │  one transaction/batch│
                                            └───────────┬───────────┘
                                                        │ parameterised SQL
                                                        ▼
                                            ┌───────────────────────┐
                                            │ PostgreSQL  meshdb    │
                                            │  messages (id PK)     │
                                            └───────────┬───────────┘
                                                        │ GET /api/messages
                                                        ▼
                                            React + Leaflet dashboard (Person 4)
```

Four endpoints only: `GET /` (health), `POST /api/messages` (single report), `POST /api/sync`
(bulk), `GET /api/messages` (dashboard read with filters). The HTTP layer is deliberately thin:
`routes/messages.js` validates and delegates, `services/messageService.js` owns transactions and
SQL, `merge.js` is a pure function with no Express or `pg` import, `mapping.js` is the only place
camelCase becomes snake_case. That separation is what makes the merge testable without a database
and the database testable without HTTP.

## 3. Database schema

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

CREATE INDEX IF NOT EXISTS idx_messages_urgency   ON messages (urgency DESC);
CREATE INDEX IF NOT EXISTS idx_messages_status    ON messages (status);
CREATE INDEX IF NOT EXISTS idx_messages_timestamp ON messages (timestamp DESC);
```

Design notes:

- **`id` is the primary key.** The phone generates a UUID once; the database therefore makes
  duplicate reports impossible at the storage layer, independent of application logic.
- **`timestamp BIGINT` in milliseconds**, matching `System.currentTimeMillis()`. `pg` returns BIGINT
  as a *string* to protect precision; the mapping layer converts with `Number()` and **refuses** any
  value outside `Number.MAX_SAFE_INTEGER` instead of silently rounding it.
- **`DOUBLE PRECISION`** for coordinates (Leaflet consumes JS numbers directly).
- Two indexes cover the dashboard's filter/order pattern; the third (`timestamp DESC`) removes the
  sort inside each urgency band. `EXPLAIN` for the dashboard query shows an index scan on
  `idx_messages_urgency` followed by the primary key.
- **CHECK constraints** on `type`, `status`, `urgency` and `timestamp >= 0` defend the contract even
  against a manual `psql` insert. `schema.sql` is idempotent, so re-running it on a teammate's
  machine adds what is missing and destroys nothing.

## 4. camelCase to snake_case mapping

JSON is camelCase because Gson on Android and React on the dashboard both use those names; SQL is
snake_case because that is PostgreSQL convention. The translation exists in exactly one file
(`src/mapping.js`):

| JSON | SQL |
|---|---|
| `originDeviceId` | `origin_device_id` |
| every other field | unchanged |

```javascript
function toRow(message) {            // JSON -> SQL
  return { ..., origin_device_id: message.originDeviceId, ... };
}
function toJson(row) {               // SQL -> JSON
  return { ..., originDeviceId: row.origin_device_id, ... };
}
```

Person 4 never renames a key and the dashboard never sees `origin_device_id`; a test asserts the exact
nine camelCase keys and the absence of the snake_case one.

## 5. API endpoints

| Method | Path | Body / query | Success response |
|---|---|---|---|
| GET | `/` | — | `200` `Mesh backend running` |
| POST | `/api/messages` | one Message | `200 {"success":true}` |
| POST | `/api/sync` | `{"messages":[Message…]}` | `200 {"success":true,"count":N,"upserted":M}` |
| GET | `/api/messages` | `?status=&urgency=` | `200 [Message…]` |

`count` is what the phone sent; `upserted` is what actually changed a row after merging. `POST
/api/sync` runs the **entire batch in one transaction**: a single invalid member or SQL error rolls
back all of it, so a phone never believes a partial batch succeeded. `GET /api/messages` returns a
top-level array ordered by `urgency DESC, timestamp DESC, id ASC`; `urgency` is a minimum threshold
(`>=`), not equality.

Status codes: `200` success, `400` invalid message/query/JSON, `413` body over 2 MB, `404` unknown
route, `500` database failure. Error bodies are always `{"success":false,"error":"…"}` with optional
per-message `details`; stack traces and SQL stay in the server log.

## 6. Merge algorithm

Last-Writer-Wins per message id, implemented once (`src/merge.js`) and used by both write endpoints:

1. no stored row → insert;
2. greater `timestamp` → incoming wins;
3. smaller `timestamp` → stored row wins;
4. equal `timestamp`:
   a. `RESOLVED` beats `OPEN`;
   b. same status → lexicographically greater `description` (`String.compareTo` order);
   c. same description → deterministic order on `originDeviceId`, `type`, `urgency`, `latitude`,
      `longitude`.

Rules 1–4c are a **total order** over records, which gives the three CRDT properties:

| Property | Why |
|---|---|
| **Commutative** | the winner is the maximum of an ordered set; `max(a,b) = max(b,a)` |
| **Idempotent** | `max(a,a) = a`, so re-delivery writes nothing (`upserted: 0`) |
| **Associative** | `max(max(a,b),c) = max(a,max(b,c))`; tested over all permutations of a conflicting set |

Rule 4b is where the supplied Person 3 sample was wrong: it omitted Person 2's description tie-break
entirely and kept the stored row on equal timestamps, which would make a phone and the server
disagree. Rule 4c additionally fixes an order-dependence in Person 2's `pickTie`
(`compareTo(...) >= 0` means "last arrival wins" when description is also equal). Both deviations are
documented in `API_CONTRACT.md §5` with the exact Java change requested from Person 2, and the shared
matrix `test/fixtures/merge-cases.json` lets the two implementations be checked against identical
inputs.

### Concurrency

A read-compare-write sequence is a lost-update race. Each merge instead takes a transaction-scoped
advisory lock keyed on the id before reading:

```sql
SELECT pg_advisory_xact_lock(hashtextextended($1, 0));
```

Two concurrent uploads of the same id are serialised; different ids still run in parallel; the lock
releases automatically on COMMIT/ROLLBACK. Batches acquire locks in id order, which removes the
deadlock risk between two batches covering the same ids in opposite order.

## 7. Compatibility with Person 2

| Aspect | Person 2 | Backend |
|---|---|---|
| field names/types | `Message` POJO, camelCase, `long` ms | identical, validated against the same names |
| `type` | `NEED` / `RESOURCE` | same, reject anything else |
| `status` | `OPEN` / `RESOLVED` | same |
| newer timestamp | wins | wins |
| equal timestamp | `RESOLVED` then description | identical |
| equal everything | last arrival (`>=`) | deterministic tie-break (documented refinement) |
| idempotence | `mergeIncomingList` twice → one entry | `upserted: 0`, one row |

The server and the phone therefore agree on every case Person 2's JUnit tests cover, and the backend
adds a total-order tie-break only where his code was order-dependent. `Message.equals()` compares all
nine fields, which is why the matrix fixture uses complete objects.

## 8. Testing methodology and results

Strict TDD, RED → GREEN → REFACTOR, with real PostgreSQL for every database behaviour (no database
mocks). Unit tests are separate from integration tests: `npm run test:unit` needs no database;
`npm test` runs both.

**RED evidence.** Test files were written first; the first run failed for the expected reason — five
suites, `MODULE_NOT_FOUND` for `src/merge`, `src/validation`, `src/mapping`, `app.js`, 0 passing.

**GREEN evidence, in implementation order.**

| Step | Command | Result |
|---|---|---|
| comparator implemented | `node --test test/merge.test.js` | 34 pass, 0 fail |
| validation + mapping implemented | `node --test test/validation.test.js test/mapping.test.js` | 23 pass, 0 fail |
| service/routes/app implemented | `npm test` | **99 pass, 0 fail** |

**What the suite covers (99 tests).**

- merge matrix: 13 cases including Person 2's four JUnit scenarios, plus commutativity,
  idempotence, associativity, all permutations of a conflicting set;
- validation: every field, boundaries (`urgency` 1/5, lat ±90, lon ±180, timestamp 0 and
  `MAX_SAFE_INTEGER`) and invalid values (0/6/2.5/"5", 90.0001, NaN, Infinity, -1, 1.5, unsafe int);
- mapping: round trip, exact camelCase keys, BIGINT → Number, refusal of lossy timestamps;
- API: health, insert, array shape and ordering, four filter combinations, invalid query params,
  400/404/413, malformed JSON followed by a successful request (process survives);
- sync: empty batch, multi-message batch, duplicate ids in one batch, older-loses/newer-wins,
  equal-timestamp tie-break in both orders, full rollback on one invalid member, rollback preserving
  earlier commits, repeated sync `upserted: 0`, mixed batch counts, 12 concurrent uploads of one id,
  6 concurrent disjoint batches (30 rows), two concurrent batches with reversed id order (deadlock
  check);
- compatibility: the exact Retrofit/Gson payload shape from `CloudSync.java`, dashboard-shaped
  queries, and the `:3001` CORS preflight.

**Manual verification against a running server and live database** (not only HTTP responses):

| Check | Observed |
|---|---|
| `GET /` | `200 Mesh backend running` |
| `GET /` via laptop LAN IPv4 | `200 Mesh backend running` (server bound to `0.0.0.0`) |
| insert, then newer `RESOLVED`, then older `OPEN` | final row `RESOLVED`, `timestamp=1790000100000`; the older upload was discarded |
| `SELECT id,status,timestamp,origin_device_id` | one row, `origin_device_id` populated, ms timestamp intact |
| `POST /api/sync` ×3 | `count:3, upserted:3` |
| repeat one of them | `count:1, upserted:0`, row count unchanged |
| `?status=OPEN`, `?urgency=4`, `?status=OPEN&urgency=4` | correct subsets; `urgency=4` returned 4 **and** 5 |
| invalid `type`, malformed JSON, unknown route | `400` with field detail, `400`, `404`; health still `200` afterwards |
| CORS preflight from `http://localhost:3001` | `204` with allow headers |

**Not tested, because the code is not in the repository:** a physical phone uploading through
`CloudSync.java` (file and Retrofit dependencies absent) and the React dashboard rendering pins
(`dashboard/` absent). These stay open as team-level acceptance tests; the backend side of both
boundaries is covered by the compatibility tests above.

## 9. LAN integration

Phones cannot use `localhost`. `index.js` binds `0.0.0.0`, so the API is reachable at
`http://<laptop-IPv4>:3000/`; this was verified by requesting the health endpoint through the
machine's LAN IPv4. Person 1 must keep a trailing slash in the Retrofit base URL
(`http://192.168.x.x:3000/`) and add `INTERNET` plus `usesCleartextTraffic="true"`. Windows Defender
must allow Node on private networks. If campus Wi-Fi isolates clients, the laptop hotspot is the
fallback.

## 10. Optional deployment

Render/Railway with root directory `backend`, `npm start`, and a managed PostgreSQL. Only the `PG*`
environment variables change; no source change and no committed credentials. Free tiers sleep, so
the local server remains the demo fallback and must be started before presenting. Deployment was
**not** performed in this phase: local development, the test suite and LAN access are the verified
deliverables.

## 11. Security limitations

Stated plainly, because overstating security in a disaster tool is worse than having none:

- **No authentication or authorization** — anyone who can reach port 3000 can read or write reports.
- **No encryption** — LAN traffic is cleartext HTTP (`usesCleartextTraffic`), so a shared Wi-Fi can
  observe reports.
- **No rate limiting, no audit log, no device identity verification** — `originDeviceId` is
  self-reported (`Build.MODEL`).
- **Clocks are trusted** — LWW inherits clock skew; a wrong device clock can win incorrectly.
- **No deletion/expiry**, and no field-level merging: concurrent edits to different fields of one
  report resolve to one whole record.
- **2 MB body cap** and validation protect the process from malformed or oversized input, but not
  from a determined attacker.

Input validation, parameterised SQL (no string-built queries), a 2 MB limit, sanitised error
responses, connection pooling and graceful shutdown reduce accidental failure; they are not a
security model. The system is appropriate for a classroom LAN demonstration, not for real emergency
operations.
