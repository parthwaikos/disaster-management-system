'use strict';

/**
 * PostgreSQL connection pool.
 *
 * Configuration comes from environment variables (see .env.example) so the same
 * code runs against a laptop database, a CI database or a hosted instance without
 * editing source. Passwords are never hard-coded.
 */

require('dotenv').config();

const { Pool } = require('pg');

/**
 * @param {object} [overrides] pool options merged over the environment config
 *                             (tests pass their own database name)
 */
function createPool(overrides = {}) {
  const pool = new Pool({
    user: process.env.PGUSER || 'postgres',
    host: process.env.PGHOST || 'localhost',
    database: process.env.PGDATABASE || 'meshdb',
    password: process.env.PGPASSWORD || undefined,
    port: Number(process.env.PGPORT || 5432),
    max: Number(process.env.PGPOOL_MAX || 10),
    idleTimeoutMillis: 30_000,
    connectionTimeoutMillis: 5_000,
    ...overrides,
  });

  // An idle client error must never crash the process: log it, let pg discard
  // the client, and keep serving the next request.
  pool.on('error', (error) => {
    console.error(`[DB] idle client error: ${error.message}`);
  });

  return pool;
}

/** The application pool (used by index.js). */
const pool = createPool();

async function closePool() {
  await pool.end();
}

module.exports = { pool, createPool, closePool };
