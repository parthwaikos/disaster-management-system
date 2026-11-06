'use strict';

/**
 * Test database helper.
 *
 * Integration tests run against a REAL PostgreSQL database (no mocks).
 * The database name must end in `_test` so a mistyped configuration can never
 * truncate the development database.
 */

const path = require('node:path');
const fs = require('node:fs');
const { Pool } = require('pg');

require('dotenv').config({ path: path.join(__dirname, '..', '..', '.env') });

const TEST_DATABASE = process.env.TEST_PGDATABASE || 'meshdb_test';

if (!/_test$/.test(TEST_DATABASE)) {
  throw new Error(
    `Refusing to run destructive tests against "${TEST_DATABASE}": the test database name must end in "_test".`
  );
}

const config = {
  user: process.env.PGUSER || 'postgres',
  host: process.env.PGHOST || 'localhost',
  database: TEST_DATABASE,
  password: process.env.PGPASSWORD,
  port: Number(process.env.PGPORT || 5432),
};

let pool = null;

function setupHelp(error) {
  return new Error(
    [
      `Integration tests need the PostgreSQL test database "${TEST_DATABASE}".`,
      `Connection ${config.user}@${config.host}:${config.port}/${config.database} failed: ${error.message}`,
      '',
      'Setup:',
      '  1. Start PostgreSQL (service or pg_ctl).',
      `  2. Create the database:  createdb ${TEST_DATABASE}`,
      '  3. Apply the schema:     npm run db:schema',
      '  4. Copy .env.example to .env and set PGUSER / PGPASSWORD / PGHOST / PGPORT.',
      '',
      'The tests do not skip when the database is missing: a silent skip would hide a broken build.',
    ].join('\n')
  );
}

async function connect() {
  const candidate = new Pool({ ...config, max: 10 });
  try {
    await candidate.query('SELECT 1');
  } catch (error) {
    await candidate.end().catch(() => {});
    throw setupHelp(error);
  }
  return candidate;
}

/**
 * Returns a connected pool with the schema applied. Throws a setup error when
 * the test database is unavailable.
 */
async function getTestPool() {
  if (pool) return pool;

  pool = await connect();

  const schema = fs.readFileSync(path.join(__dirname, '..', '..', 'schema.sql'), 'utf8');
  try {
    await pool.query(schema);
  } catch (error) {
    await closeTestPool();
    throw new Error(`Could not apply schema.sql to "${TEST_DATABASE}": ${error.message}`);
  }

  return pool;
}

/** Removes all rows so each test starts from a known state. */
async function resetMessages() {
  const active = await getTestPool();
  await active.query('TRUNCATE TABLE messages');
}

async function closeTestPool() {
  if (!pool) return;
  const active = pool;
  pool = null;
  await active.end();
}

module.exports = {
  TEST_DATABASE,
  getTestPool,
  resetMessages,
  closeTestPool,
};
