'use strict';

/**
 * Last-Writer-Wins merge for one message id.
 *
 * This module is the server-side twin of Person 2's
 * `com.disastermesh.meshapp.MessageStore.merge`. It is pure: no Express, no
 * database, no I/O. Both write endpoints (POST /api/messages and POST /api/sync)
 * go through it, so the merge rule exists in exactly one place.
 *
 * Rules, in order (see API_CONTRACT.md section 4):
 *   1. No stored record            -> incoming wins.
 *   2. Greater timestamp           -> incoming wins.
 *   3. Smaller timestamp           -> stored record wins.
 *   4. Equal timestamp:
 *      a. RESOLVED beats OPEN.
 *      b. Same status -> greater description wins.
 *      c. Same description -> total-order tie-break on the remaining fields.
 *
 * Person 2's `pickTie` uses `description.compareTo(...) >= 0`, so when the
 * timestamp, status AND description are all equal the last arrival wins. That
 * is not commutative: two phones could store different coordinates for the same
 * id. Rule 4c replaces "last arrival" with a deterministic answer so the store
 * is a true LWW register. This is the one deliberate refinement over Person 2's
 * code; it is documented in API_CONTRACT.md section 5 for his sign-off.
 *
 * Because rules 1-4c are a total order over records, the merge is commutative,
 * associative and idempotent (tested in test/merge.test.js).
 */

const STATUS_RANK = Object.freeze({ OPEN: 0, RESOLVED: 1 });

/**
 * Order of the fields used for the final deterministic tie-break.
 * Applied only after timestamp, status and description are equal.
 */
const TIE_BREAK_FIELDS = Object.freeze(['originDeviceId', 'type', 'urgency', 'latitude', 'longitude']);

const asText = (value) => (value === null || value === undefined ? '' : String(value));

/**
 * Compares two strings the way Java's String.compareTo does: by UTF-16 code
 * unit. JavaScript's < and > operators use exactly that ordering, unlike
 * localeCompare, which must not be used here.
 */
function compareText(a, b) {
  const left = asText(a);
  const right = asText(b);
  if (left === right) return 0;
  return left > right ? 1 : -1;
}

function compareNumbers(a, b) {
  const left = Number(a);
  const right = Number(b);
  if (left === right) return 0;
  return left > right ? 1 : -1;
}

/**
 * Total order over messages that share an id.
 * @returns {number} 1 when `a` is the winner over `b`, -1 when `b` wins, 0 when
 *                   every contract field is equal (the records are identical).
 */
function compareMessages(a, b) {
  const byTimestamp = compareNumbers(a.timestamp, b.timestamp);
  if (byTimestamp !== 0) return byTimestamp;

  const byStatus = compareNumbers(STATUS_RANK[a.status] ?? -1, STATUS_RANK[b.status] ?? -1);
  if (byStatus !== 0) return byStatus;

  const byDescription = compareText(a.description, b.description);
  if (byDescription !== 0) return byDescription;

  for (const field of TIE_BREAK_FIELDS) {
    const comparison =
      typeof a[field] === 'number' && typeof b[field] === 'number'
        ? compareNumbers(a[field], b[field])
        : compareText(a[field], b[field]);
    if (comparison !== 0) return comparison;
  }

  return 0;
}

/**
 * @returns {boolean} true when the incoming record must be written and the
 *                    stored record replaced. An identical re-delivery returns
 *                    false so repeated syncs perform no writes.
 */
function shouldReplace(existing, incoming) {
  if (!existing) return true;
  return compareMessages(incoming, existing) > 0;
}

/**
 * Pure merge of one record pair. Never mutates its arguments.
 * @returns {object} the winning record.
 */
function mergeMessage(existing, incoming) {
  if (!existing) return { ...incoming };
  return shouldReplace(existing, incoming) ? { ...incoming } : { ...existing };
}

/**
 * Merges a list of records (possibly containing several versions of the same
 * id) into one record per id. Used by tests and callers that need the whole
 * set; the database service merges row by row inside a transaction.
 */
function mergeAll(incomingMessages) {
  const byId = new Map();
  for (const message of incomingMessages) {
    byId.set(message.id, mergeMessage(byId.get(message.id), message));
  }
  return [...byId.values()];
}

module.exports = {
  STATUS_RANK,
  TIE_BREAK_FIELDS,
  compareMessages,
  shouldReplace,
  mergeMessage,
  mergeAll,
};
