# Person 1 + Person 2 + Person 3 + Person 4 integration notes

Integration of the Android/connectivity work (Person 1) with the data, persistence
and algorithm work (Person 2), the Express/PostgreSQL API (Person 3, already on
`main`) and the Ops Console dashboard (Person 4, merged from `origin/main`).
Nothing was pushed; changes are in the working tree for review.

## One data path

```
MainActivity / ReportAdapter
        |
        v
MessageRepository  (db/MessageRepository.java)   <- one repository, background executor
        |-> Mappers (Message <-> MessageEntity, isLocal carried explicitly)
        |-> MessageStore.merge (canonical merge policy)
        |-> SyncDiff (IDS/NEED set differences)
        |-> SendQueue (outgoing order)
        v
MessageDao -> AppDatabase ("mesh.db", Room v2)
```

* `MessageDatabase` (Person 2's parallel Room stack) was removed; `AppDatabase`
  is the only `@Database`.
* The database file keeps the name earlier builds already used (`mesh.db`) so
  stored reports are not orphaned. `isLocal` was added with an explicit
  `MIGRATION_1_2` (`ALTER TABLE messages ADD COLUMN isLocal INTEGER NOT NULL
  DEFAULT 0`) instead of `fallbackToDestructiveMigration()`, which would have
  erased offline reports.
* `isLocal` is Room-only metadata. It is never added to the network JSON, and an
  incoming relayed update keeps the stored flag (`Mappers.toEntity(message,
  existing)`), so a locally created report cannot silently become "received".
* `MessageStore` is now stateless: it only decides the winner. The repository
  loads the stored row, applies the policy and persists the result, so there is
  no second in-memory source of truth.

## Frozen nine-field contract

`id:String`, `type:"NEED"|"RESOURCE"`, `urgency:int 1..5`,
`description:String (non-empty)`, `latitude:double -90..90`,
`longitude:double -180..180`, `timestamp:long epoch milliseconds`,
`originDeviceId:String (non-empty)`, `status:"OPEN"|"RESOLVED"`.

Matches `backend/src/validation.js`. `POST /api/sync` body `{messages:[...]}`
returns `{success, count, upserted}`, which is what `CloudSync.SyncResponse`
reads (verified against `backend/src/routes/messages.js`).

## Merge policy (identical on Android and backend)

`MessageStore.compare` is the twin of `backend/src/merge.js`:

1. greater `timestamp` wins;
2. equal timestamp: `RESOLVED` beats `OPEN`;
3. equal status: greater `description` wins;
4. equal description: `originDeviceId`, `type`, `urgency`, `latitude`, `longitude`.

The order is total, so the winner does not depend on arrival order. This replaces
Person 2's "last arrival wins" fallback, which was not commutative.
`RESOLVED` is not terminal: a genuinely newer `OPEN` transition wins.

## Protocol

* `IDS:` peer advertises ids. Receiver replies with `NEED:` for ids it lacks and
  sends `MSG:` payloads for ids the peer lacks. **IDS is never answered with
  another IDS**, which removes the ping-pong loop in the earlier MainActivity.
* `NEED:` requests specific ids; only locally stored reports are sent, ordered by
  `SendQueue` (urgency DESC, timestamp DESC, id ASC).
* `MSG:` is validated and normalised (`normalizeIncoming`): blank id is rejected,
  urgency is clamped to 1..5, unknown type/status are normalised, blank
  description becomes a placeholder, and the original id, timestamp and
  `originDeviceId` are preserved.
* `MessageDeduplicator` is connected to the real send path in `MeshManager`:
  `tryBeginSend` before `sendPayload`, `markSent` on Nearby transfer success,
  `markFailed` on failure/cancel, `clearDevice` on disconnect. Sends to another
  peer are never blocked.
* Nearby does not expose the payload id of an outgoing payload
  (`sendPayload` returns `Task<Void>` in play-services-nearby 19.3.0), so
  reservations are matched to transfer updates per peer in send order; control
  payloads take a slot of their own.

## Other changes

* `UrgencyScorer` runs once at report creation and only raises the user's choice
  (`max(user, heuristic)`, clamped 1..5).
* `CloudSync` base URL is configurable (`CloudSync.setBaseUrl`) and is logged
  before upload; the default is the demo LAN address. A failed upload keeps local
  reports and reports the HTTP error.
* `description.substring(...)` in the UI log is replaced by a null-safe
  `preview()` helper.

## Person 3 <-> Person 4 (dashboard) wiring

The console was written against an imagined API. Three mismatches were closed:

| Mismatch | Fix |
|---|---|
| Dashboard called `PATCH /api/messages/{id}`, which did not exist | Added `PATCH /api/messages/:id` (+ `validateStatusUpdate`, `updateStatus`). Only `status` is writable. |
| Default field mapping was `urgencyScore` / `message` / `senderName`; the backend sends `urgency` / `description` / `originDeviceId` | Defaults now point at the real contract keys (`dashboard/public/index.html`), and the config storage key was bumped to `_v2` so a stale saved mapping cannot override them. |
| Console states `INCOMING` / `DISPATCHED` / `RESCUED` vs stored `OPEN` / `RESOLVED` | Translated in one place each way (`OPERATOR_STATUS_TO_BACKEND`, `BACKEND_STATUS_TO_OPERATOR`). A poll can only advance an incident, never roll it back. |

Also fixed:

* `urgency` is 1..5 in the mesh and the console scores out of 100, so records are
  scaled on the way in (`urgency * 20`) instead of every incident landing at 5%.
* The victim node form POSTed its console-shaped packet to `/api/messages`, which
  the backend correctly rejected with `400`. It now sends the nine-field
  contract (`type: NEED`, `status: OPEN`, urgency derived from the score).
* Default API URLs follow the page's own host on port 3000, so opening the console
  through the laptop's LAN IP works without editing configuration.

The dashboard still runs on its own seed data when the backend is unreachable,
which is why the mismatch was invisible in a demo.

## Checks run

```
./gradlew :app:testDebugUnitTest   -> 35 tests, 0 failures
./gradlew :app:assembleDebug       -> BUILD SUCCESSFUL
cd backend && npm run test:unit    -> merge/validation/mapping suites (no database needed)
```

The backend integration suites (`messages.api.test.js`, `sync.api.test.js`) need a
real `meshdb_test` and were not run here. The dashboard's inline script was
syntax-checked, not driven in a browser.

## Not done / still open

* Nothing has been run end to end: no phones, no PostgreSQL, no dashboard against
  a live backend. The `PATCH` route and its tests were added but the integration
  suite that covers it needs a database.
* The dashboard's assigned rescue unit is console-only; it is not stored, so a
  reload loses the dispatch assignment. Which unit responded is not in the nine-field
  contract and adding it would change Person 2/3's schema.
* Application-level ACK after receiver persistence was not implemented; Nearby
  transfer success is still only transport-level confirmation.
* `saveWithMerge`/`loadAll` are asynchronous now; `allowMainThreadQueries` was
  removed, so any future caller must use the repository callbacks.
* Device-to-device relay, reconnect/retry and backend upload were not exercised;
  they need two or three physical phones plus a running Postgres/Express pair.
* `timestamp` is still the report's event time; there is no separate
  `updatedAt`, so re-opening a report must advance `timestamp`.
