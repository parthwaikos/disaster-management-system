'use strict';

/**
 * Message persistence and merge orchestration.
 *
 * The merge comparator lives in ../merge.js and is the ONLY place a winning
 * record is chosen. This service only decides how to store that decision
 * safely.
 *
 * Concurrency strategy
 * --------------------
 * A naive "SELECT row, compare in JS, UPDATE row" is a lost-update race: two
 * concurrent syncs can both read the old row, both decide they win, and the
 * slower one overwrites the faster one.
 *
 * Every merge therefore runs inside a transaction that first takes a
 * transaction-scoped advisory lock on the message id:
 *
 *     SELECT pg_advisory_xact_lock(hashtextextended($1, 0))
 *
 * The lock is keyed on the id, so:
 *   - two syncs carrying the same id are serialised and cannot interleave;
 *   - syncs carrying different ids still run in parallel;
 *   - the lock is released automatically on COMMIT or ROLLBACK, so a crashed
 *     request cannot leave an id locked.
 *
 * The comparator is then applied to the freshly read row while holding the
 * lock, and a write happens only when the incoming record genuinely wins. The
 * database unique key on `id` additionally guarantees one row per report.
 *
 * Batches are sorted by id before locking so two concurrent batches acquire
 * locks in the same global order and cannot deadlock.
 */

const { TO_JSON_COLUMNS, toRow, toJson } = require('../mapping');
const { shouldReplace } = require('../merge');

const INSERT_SQL = `
  INSERT INTO messages
    (id, type, urgency, description, latitude, longitude, timestamp, origin_device_id, status)
  VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9)
`;

const UPDATE_SQL = `
  UPDATE messages SET
    type = $2,
    urgency = $3,
    description = $4,
    latitude = $5,
    longitude = $6,
    timestamp = $7,
    origin_device_id = $8,
    status = $9
  WHERE id = $1
`;

const SELECT_SQL = `SELECT ${TO_JSON_COLUMNS} FROM messages WHERE id = $1`;

const UPDATE_STATUS_SQL = `
  UPDATE messages SET status = $2
  WHERE id = $1
  RETURNING ${TO_JSON_COLUMNS}
`;

const rowParams = (row) => [
  row.id,
  row.type,
  row.urgency,
  row.description,
  row.latitude,
  row.longitude,
  row.timestamp,
  row.origin_device_id,
  row.status,
];

/**
 * Merges one message inside an existing transaction.
 *
 * @param {import('pg').PoolClient} client client inside BEGIN..COMMIT
 * @param {object} message validated camelCase message
 * @returns {Promise<{ changed: boolean, inserted: boolean }>}
 */
async function upsertMessage(client, message) {
  const row = toRow(message);

  // Serialise concurrent merges for this id for the rest of the transaction.
  await client.query('SELECT pg_advisory_xact_lock(hashtextextended($1, 0))', [row.id]);

  const existing = await client.query(SELECT_SQL, [row.id]);
  const current = existing.rows.length > 0 ? toJson(existing.rows[0]) : null;

  if (!shouldReplace(current, message)) {
    return { changed: false, inserted: false };
  }

  if (current === null) {
    await client.query(INSERT_SQL, rowParams(row));
    return { changed: true, inserted: true };
  }

  await client.query(UPDATE_SQL, rowParams(row));
  return { changed: true, inserted: false };
}

/** Runs `work` in a transaction, rolling back on any error. */
async function withTransaction(pool, work) {
  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    const result = await work(client);
    await client.query('COMMIT');
    return result;
  } catch (error) {
    try {
      await client.query('ROLLBACK');
    } catch (rollbackError) {
      // The original error is more useful than a rollback failure.
      console.error(`[DB] rollback failed: ${rollbackError.message}`);
    }
    throw error;
  } finally {
    client.release();
  }
}

/**
 * POST /api/messages -- insert or merge a single report.
 * @returns {Promise<{ changed: boolean, inserted: boolean }>}
 */
async function storeMessage(pool, message) {
  return withTransaction(pool, (client) => upsertMessage(client, message));
}

/**
 * POST /api/sync -- one transaction for the whole batch.
 *
 * Messages are validated by the caller before this point; an invalid member is
 * rejected before any SQL runs, and any database error rolls the batch back.
 *
 * @param {import('pg').Pool} pool
 * @param {object[]} messages validated messages
 * @returns {Promise<{ count: number, upserted: number, inserted: number, updated: number, unchanged: number }>}
 */
async function syncMessages(pool, messages) {
  return withTransaction(pool, async (client) => {
    // Deterministic lock ordering: prevents deadlock between concurrent batches.
    const ordered = [...messages].sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0));

    let upserted = 0;
    let inserted = 0;
    let updated = 0;

    for (const message of ordered) {
      const result = await upsertMessage(client, message);
      if (result.changed) {
        upserted += 1;
        if (result.inserted) inserted += 1;
        else updated += 1;
      }
    }

    return {
      count: messages.length,
      upserted,
      inserted,
      updated,
      unchanged: messages.length - upserted,
    };
  });
}

/**
 * GET /api/messages -- dashboard read path.
 * Returns a plain array of camelCase messages.
 *
 * @param {import('pg').Pool} pool
 * @param {{ status?: string, urgency?: number }} filters validated filters
 */
async function listMessages(pool, filters = {}) {
  const conditions = [];
  const params = [];

  if (filters.status) {
    params.push(filters.status);
    conditions.push(`status = $${params.length}`);
  }

  if (filters.urgency !== undefined) {
    params.push(filters.urgency);
    // Minimum threshold, not equality: ?urgency=4 includes 5.
    conditions.push(`urgency >= $${params.length}`);
  }

  const where = conditions.length > 0 ? ` WHERE ${conditions.join(' AND ')}` : '';
  const sql = `
    SELECT ${TO_JSON_COLUMNS}
    FROM messages${where}
    ORDER BY urgency DESC, timestamp DESC, id ASC
  `;

  const { rows } = await pool.query(sql, params);
  return rows.map(toJson);
}

/**
 * PATCH /api/messages/:id -- the dashboard's dispatch / close action.
 *
 * Only `status` is writable. It is the one field the dashboard owns that the
 * mesh contract already carries, so an operator action can never overwrite a
 * fresher description, location or urgency that a phone reported.
 *
 * A single UPDATE is atomic on its own, so no transaction or advisory lock is
 * needed: there is nothing to read-compare-write here, and a concurrent sync
 * either runs before this statement or after it.
 *
 * @param {import('pg').Pool} pool
 * @param {string} id
 * @param {'OPEN'|'RESOLVED'} status validated status
 * @returns {Promise<object|null>} updated message, or null when the id is unknown
 */
async function updateStatus(pool, id, status) {
  const { rows } = await pool.query(UPDATE_STATUS_SQL, [id, status]);
  return rows.length > 0 ? toJson(rows[0]) : null;
}

module.exports = {
  upsertMessage,
  storeMessage,
  syncMessages,
  listMessages,
  updateStatus,
};
