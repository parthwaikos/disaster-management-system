'use strict';

/**
 * Embedded SQLite store (Node's built-in `node:sqlite`, no dependency).
 *
 * This is the fallback used when PostgreSQL is not installed or not running.
 * It implements exactly the same store interface as the PostgreSQL store, so
 * the routes and the merge rule are shared: only the persistence engine
 * changes. The file lives in backend/data/mesh.db and survives restarts, so a
 * laptop without a database server can still act as the mesh controller.
 */

const fs = require('node:fs');
const path = require('node:path');
const { DatabaseSync } = require('node:sqlite');

const { toJson } = require('../mapping');
const { shouldReplace } = require('../merge');

const SCHEMA = `
  CREATE TABLE IF NOT EXISTS messages (
    id TEXT PRIMARY KEY,
    type TEXT NOT NULL,
    urgency INTEGER NOT NULL,
    description TEXT,
    latitude REAL,
    longitude REAL,
    timestamp INTEGER NOT NULL,
    origin_device_id TEXT,
    status TEXT NOT NULL
  );
  CREATE INDEX IF NOT EXISTS idx_messages_urgency ON messages (urgency DESC);
  CREATE INDEX IF NOT EXISTS idx_messages_status ON messages (status);
  CREATE INDEX IF NOT EXISTS idx_messages_timestamp ON messages (timestamp DESC);
`;

const COLUMNS =
  'id, type, urgency, description, latitude, longitude, timestamp, origin_device_id, status';

const DEFAULT_FILE = path.join(__dirname, '..', '..', 'data', 'mesh.db');

/**
 * @param {{ file?: string }} [options]
 */
function createSqliteStore(options = {}) {
  const file = options.file || process.env.SQLITE_FILE || DEFAULT_FILE;

  if (file !== ':memory:') {
    fs.mkdirSync(path.dirname(file), { recursive: true });
  }

  const db = new DatabaseSync(file);
  db.exec('PRAGMA journal_mode = WAL');
  db.exec(SCHEMA);

  const selectById = db.prepare(`SELECT ${COLUMNS} FROM messages WHERE id = ?`);

  const insert = db.prepare(`
    INSERT INTO messages
      (id, type, urgency, description, latitude, longitude, timestamp, origin_device_id, status)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
  `);

  const update = db.prepare(`
    UPDATE messages SET
      type = ?, urgency = ?, description = ?, latitude = ?, longitude = ?,
      timestamp = ?, origin_device_id = ?, status = ?
    WHERE id = ?
  `);

  const updateStatusStmt = db.prepare('UPDATE messages SET status = ? WHERE id = ?');
  const countStmt = db.prepare('SELECT count(*) AS n FROM messages');

  /** Positional values for the INSERT, from a camelCase message. */
  const rowValues = (message) => [
    message.id,
    message.type,
    message.urgency,
    message.description,
    message.latitude,
    message.longitude,
    message.timestamp,
    message.originDeviceId,
    message.status,
  ];

  const read = (id) => {
    const found = selectById.get(id);
    return found ? toJson(found) : null;
  };

  /** Merges one message; must be called inside a transaction. */
  function mergeInTransaction(message) {
    const existing = read(message.id);

    if (!shouldReplace(existing, message)) {
      return { changed: false, inserted: false };
    }

    if (existing === null) {
      insert.run(...rowValues(message));
      return { changed: true, inserted: true };
    }

    update.run(
      message.type,
      message.urgency,
      message.description,
      message.latitude,
      message.longitude,
      message.timestamp,
      message.originDeviceId,
      message.status,
      message.id
    );
    return { changed: true, inserted: false };
  }

  function inTransaction(work) {
    db.exec('BEGIN IMMEDIATE');
    try {
      const result = work();
      db.exec('COMMIT');
      return result;
    } catch (error) {
      try {
        db.exec('ROLLBACK');
      } catch (rollbackError) {
        console.error(`[DB] sqlite rollback failed: ${rollbackError.message}`);
      }
      throw error;
    }
  }

  return {
    kind: 'sqlite',
    description: file,

    async upsert(message) {
      return inTransaction(() => mergeInTransaction(message));
    },

    async sync(messages) {
      return inTransaction(() => {
        let inserted = 0;
        let updated = 0;

        // Same deterministic order as the PostgreSQL store.
        const ordered = [...messages].sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0));

        for (const message of ordered) {
          const result = mergeInTransaction(message);
          if (result.changed) {
            if (result.inserted) inserted += 1;
            else updated += 1;
          }
        }

        const upserted = inserted + updated;
        return {
          count: messages.length,
          upserted,
          inserted,
          updated,
          unchanged: messages.length - upserted,
        };
      });
    },

    async list(filters = {}) {
      const conditions = [];
      const params = [];

      if (filters.status) {
        conditions.push('status = ?');
        params.push(filters.status);
      }

      if (filters.urgency !== undefined) {
        conditions.push('urgency >= ?');
        params.push(filters.urgency);
      }

      const where = conditions.length > 0 ? ` WHERE ${conditions.join(' AND ')}` : '';
      const rows = db
        .prepare(
          `SELECT ${COLUMNS} FROM messages${where}
           ORDER BY urgency DESC, timestamp DESC, id ASC`
        )
        .all(...params);

      return rows.map(toJson);
    },

    async updateStatus(id, status) {
      const existing = read(id);
      if (!existing) return null;

      updateStatusStmt.run(status, id);
      return { ...existing, status };
    },

    async count() {
      return countStmt.get().n;
    },

    async ping() {
      return true;
    },

    async close() {
      db.close();
    },
  };
}

module.exports = { createSqliteStore, DEFAULT_FILE };
