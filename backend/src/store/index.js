'use strict';

/**
 * Chooses the storage engine at startup.
 *
 *   1. PostgreSQL, when the server answers the configured PGHOST/PGPORT.
 *      This is the intended deployment: transactional merge with advisory locks.
 *   2. Embedded SQLite (Node's built-in `node:sqlite`), when PostgreSQL is not
 *      installed, not running, or unreachable.
 *
 * The fallback exists because a demo laptop without a database server used to
 * turn every phone upload into HTTP 500 "Server error". The API now always
 * starts with a working store, persists to disk, and reports which engine it
 * picked on /api/health.
 *
 * Set STORE=postgres to make a missing database a startup error instead of a
 * silent fallback, or STORE=sqlite to skip PostgreSQL entirely.
 */

const logger = require('../logger');

const PROBE_TIMEOUT_MS = 2000;

async function openPostgres() {
  // Required lazily so the SQLite path never builds a pg Pool.
  const { createPool } = require('../db');
  const pool = createPool({ connectionTimeoutMillis: PROBE_TIMEOUT_MS, max: 10 });

  // Never let an idle-client error crash the process; the pool drops the client.
  pool.on('error', (error) => {
    logger.error('[DB] idle client error', error);
  });

  try {
    await pool.query('SELECT 1');
  } catch (error) {
    await pool.end().catch(() => {});
    throw error;
  }

  const { createPgStore } = require('./pgStore');
  return createPgStore(pool);
}

/**
 * @returns {Promise<{ kind: string, description: string }>} an open store
 */
async function openStore() {
  const preference = String(process.env.STORE || '').toLowerCase();

  if (preference !== 'sqlite') {
    try {
      const store = await openPostgres();
      logger.info('[DB] using PostgreSQL');
      return store;
    } catch (error) {
      if (preference === 'postgres') {
        throw new Error(
          `STORE=postgres but the database is unreachable: ${error.message}\n` +
            'Start PostgreSQL (or remove STORE from .env to use the embedded SQLite store).'
        );
      }
      const reason = error && (error.message || error.code) ? (error.message || error.code) : String(error);
      logger.warn(
        `[DB] PostgreSQL unreachable (${reason}) -- falling back to the embedded SQLite store`
      );
    }
  }

  const { createSqliteStore } = require('./sqliteStore');
  const store = createSqliteStore();
  logger.info(`[DB] using embedded SQLite at ${store.description}`);
  return store;
}

module.exports = { openStore };
