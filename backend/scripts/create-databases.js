'use strict';

/**
 * Creates the application database and the isolated test database if they do
 * not exist. Idempotent: safe to run on every checkout.
 *
 *   npm run db:create
 */

const path = require('node:path');
const { Client } = require('pg');

require('dotenv').config({ path: path.join(__dirname, '..', '.env') });

const APP_DATABASE = process.env.PGDATABASE || 'meshdb';
const TEST_DATABASE = process.env.TEST_PGDATABASE || 'meshdb_test';

if (!/_test$/.test(TEST_DATABASE)) {
  throw new Error(`Refusing to create "${TEST_DATABASE}": the test database name must end in "_test".`);
}

async function main() {
  const client = new Client({
    user: process.env.PGUSER || 'postgres',
    host: process.env.PGHOST || 'localhost',
    password: process.env.PGPASSWORD || undefined,
    port: Number(process.env.PGPORT || 5432),
    database: 'postgres',
  });

  await client.connect();

  for (const name of [APP_DATABASE, TEST_DATABASE]) {
    const existing = await client.query('SELECT 1 FROM pg_database WHERE datname = $1', [name]);
    if (existing.rowCount === 0) {
      // CREATE DATABASE cannot be parameterised; the name is validated above
      // and comes from configuration, not from a request.
      await client.query(`CREATE DATABASE "${name}"`);
      console.log(`created database ${name}`);
    } else {
      console.log(`database ${name} already exists`);
    }
  }

  await client.end();
}

main().catch((error) => {
  console.error(`db:create failed: ${error.message}`);
  process.exitCode = 1;
});
