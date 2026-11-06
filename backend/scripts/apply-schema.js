'use strict';

/**
 * Applies schema.sql to the configured database.
 *
 *   npm run db:schema                 # PGDATABASE (meshdb)
 *   node scripts/apply-schema.js meshdb_test
 *
 * The script is idempotent: schema.sql uses IF NOT EXISTS everywhere.
 */

const path = require('node:path');
const fs = require('node:fs');
const { Client } = require('pg');

require('dotenv').config({ path: path.join(__dirname, '..', '.env') });

const database = process.argv[2] || process.env.PGDATABASE || 'meshdb';

async function main() {
  const schema = fs.readFileSync(path.join(__dirname, '..', 'schema.sql'), 'utf8');

  const client = new Client({
    user: process.env.PGUSER || 'postgres',
    host: process.env.PGHOST || 'localhost',
    database,
    password: process.env.PGPASSWORD || undefined,
    port: Number(process.env.PGPORT || 5432),
  });

  await client.connect();
  await client.query(schema);
  await client.end();
  console.log(`applied schema.sql to ${database}`);
}

main().catch((error) => {
  console.error(`db:schema failed: ${error.message}`);
  process.exitCode = 1;
});
