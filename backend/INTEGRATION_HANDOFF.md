# Backend integration handoff (Person 3 → Persons 1, 2, 4)

Status of the backend boundary on branch `p3/backend-api`.
Read [API_CONTRACT.md](API_CONTRACT.md) for the authoritative field/endpoint rules.

---

## 0. What exists, and what does not

Verified in this repository right now:

| Piece | Present? | Consequence |
|---|---|---|
| Backend (`backend/`) | **yes**, implemented + tested | all four endpoints work locally on `:3000` |
| `Message.java` | yes | field names match the contract exactly |
| `MessageStore.java` (merge) | yes | server comparator matches its rules, one refinement in §2 |
| `CloudSync.java` / Retrofit deps | **no** | Android upload cannot be tested end-to-end yet |
| `INTERNET` / cleartext manifest settings | **no** | phone upload would fail until Person 1 adds them |
| React dashboard (`dashboard/`) | **no** | dashboard cannot be tested in a browser yet |
| `docs/` folder | **no** | no `test-log.md` / `report.md` yet |

So: **backend-side verification is complete; the Android and dashboard legs are blocked on
their owners' code landing on `main`.** Everything the backend can prove without their code has
been proven (see §3 and §4). Do not read this as "full-chain integration verified".

---

## 1. Person 1 — Android / `CloudSync.java`

### Contract the backend expects

```java
public interface MeshApi {
    @POST("api/sync")
    Call<SyncResponse> sync(@Body SyncRequest body);
}
```

- `BASE_URL` must keep the **trailing slash**: `http://192.168.x.x:3000/`
  (`@POST("api/sync")` is relative; without the slash Retrofit drops the last path segment).
- Body: `{ "messages": [ Message, ... ] }` — Gson serialises `Message` with the camelCase field
  names already frozen in `Message.java`.
- Response: `{ "success": true, "count": 3, "upserted": 2 }`.
  `SyncResponse` only declares `success` and `count`; both are always present, and `upserted` is
  additive (Gson ignores it).
- `timestamp` must be **milliseconds** (`System.currentTimeMillis()`), not seconds.
- Empty list is valid and returns `count: 0, upserted: 0`.

### Manifest requirements (Person 1's file, not mine)

```xml
<uses-permission android:name="android.permission.INTERNET" />
<application android:usesCleartextTraffic="true" ... >
```

Without `INTERNET` Retrofit fails immediately; without `usesCleartextTraffic` Android 9+ blocks
plain HTTP to the laptop.

### Verification sequence once CloudSync lands

```bash
# 1. backend running
cd backend && npm start

# 2. health from the laptop
curl http://localhost:3000/

# 3. health from the phone browser (same Wi-Fi)
#    http://<laptop-IPv4>:3000/  ->  Mesh backend running

# 4. press "Sync to server" on the phone, then confirm the row arrived
psql -U postgres -d meshdb -c "SELECT id, type, urgency, timestamp, origin_device_id, status FROM messages ORDER BY timestamp DESC LIMIT 5;"

# 5. press Sync again: count increments, upserted is 0, no duplicate row
curl -sS http://localhost:3000/api/messages
```

Firewall: allow Node.js on private networks, or TCP 3000. Campus Wi-Fi may block device-to-device
traffic — use a laptop hotspot if the phone browser cannot load the health string.

**Already verified without the phone:** the exact Retrofit JSON shape is accepted and stored
(`test/sync.api.test.js`, case `API-16b`), the response contains `success`/`count`/`upserted`, the
server binds `0.0.0.0`, and the health endpoint answered a request sent to the laptop's LAN IPv4.

---

## 2. Person 2 — merge rule alignment

The backend implements your rules:

1. greater `timestamp` wins;
2. equal timestamps → `RESOLVED` over `OPEN`;
3. equal timestamp + same status → greater `description` (UTF-16 `compareTo`, `null` treated as `""`);
4. older `OPEN` never overwrites newer `RESOLVED` (implied by rule 1).

**One refinement, for your sign-off.** `pickTie` ends with
`descriptionA.compareTo(descriptionB) >= 0 ? a : b`, so when timestamp, status *and* description are
all equal the **last arrival** wins. That is not commutative: two phones can keep different
`latitude`/`urgency` for the same id. The backend adds a deterministic final tie-break
(`originDeviceId`, `type`, `urgency`, `latitude`, `longitude`) so the store is a true LWW register.

Recommended change in `MessageStore.pickTie`, after the description comparison returns 0:

```java
int byDevice = descriptionA.compareTo(descriptionB);
if (byDevice != 0) return byDevice >= 0 ? a : b;
// same ts, status and description: deterministic total order
if (!a.getOriginDeviceId().equals(b.getOriginDeviceId()))
    return a.getOriginDeviceId().compareTo(b.getOriginDeviceId()) > 0 ? a : b;
if (a.getUrgency() != b.getUrgency()) return a.getUrgency() > b.getUrgency() ? a : b;
if (Double.compare(a.getLatitude(), b.getLatitude()) != 0)
    return a.getLatitude() > b.getLatitude() ? a : b;
return Double.compare(a.getLongitude(), b.getLongitude()) >= 0 ? a : b;
```

The shared matrix is [`test/fixtures/merge-cases.json`](test/fixtures/merge-cases.json): 13 complete
message pairs with the expected winner. Copy it into `MessageStoreTest.java` as a parameterised test
and both implementations can be checked against the same inputs. The four cases your current JUnit
tests cover are the first five entries of that file.

One field decision the brief left open: `description` and `originDeviceId` are **required non-empty
strings** at the API. SQL columns stay nullable to preserve the supplied schema, but the backend never
writes `NULL`, so `pickTie` can never see a null description from the server.

---

## 3. Person 4 — dashboard

### Contract

```javascript
export const API_BASE = 'http://localhost:3000/api';
axios.get(`${API_BASE}/messages`, { params })   // -> array, not {data:[...]}
```

| Dashboard filter | Request | Backend behaviour |
|---|---|---|
| ALL | `GET /api/messages` | all reports |
| CRITICAL | `?urgency=5` | urgency **>=** 5 |
| OPEN | `?status=OPEN` | exact status |
| RESOLVED | `?status=RESOLVED` | exact status |
| combined (future) | `?status=OPEN&urgency=4` | AND of both |

Response is always a **top-level array** of camelCase objects with numeric `latitude`, `longitude`,
`urgency` and millisecond `timestamp`, plus `originDeviceId`. `origin_device_id` never appears on the
wire — if it does, an old backend build is running.
CORS is open (`Access-Control-Allow-Origin: *`), including the `POST` preflight, so `:3001` works.

### Verification once the dashboard lands

```bash
cd dashboard && npm run dev     # http://localhost:3001
```

Then check, in order:

1. pins appear from existing rows (`curl http://localhost:3000/api/messages` proves data exists);
2. popup shows `type`, `urgency`, `description`, `status`, `originDeviceId` — no `undefined`;
3. CRITICAL / OPEN / RESOLVED buttons change the pin set;
4. insert a new row with curl → pin appears within 5 s without F5;
5. resolve it with curl → pin colour/popup updates within 5 s.

**Already verified without the browser:** response shape and keys (`API-03`), every filter including
combined (`API-04`–`API-07c`), ordering, and the `:3001` CORS preflight (`CORS` test). The dashboard
itself has not been rendered because `dashboard/` does not exist in the repository yet.

---

## 4. Evidence log (what was actually executed)

| Check | Command | Result |
|---|---|---|
| full test suite vs real PostgreSQL | `npm test` | 99 pass, 0 fail |
| health | `curl http://localhost:3000/` | `200 Mesh backend running` |
| health via LAN IPv4 | `curl http://10.63.39.237:3000/` | `200 Mesh backend running` |
| insert + LWW | 2× `POST /api/messages` | newer `RESOLVED` kept, older `OPEN` discarded |
| bulk sync | `POST /api/sync` with 3 reports | `{"success":true,"count":3,"upserted":3}` |
| idempotent sync | same report again | `{"success":true,"count":1,"upserted":0}` |
| filters | `?status=OPEN`, `?urgency=4`, both | correct subsets, urgency 4 and 5 |
| invalid input | `type: "HELP"` | `400` + field detail, nothing stored |
| malformed JSON | truncated body | `400`, server still answering |
| unknown route | `/api/nope` | `404` JSON |
| CORS preflight | `OPTIONS /api/sync` from `:3001` | `204` with allow headers |
| database contents | `psql ... SELECT` | one row per id, `origin_device_id` populated |

Not executed, because the code is absent: a real phone uploading through Retrofit, and the React
dashboard rendering pins. Those remain team-level acceptance tests.
