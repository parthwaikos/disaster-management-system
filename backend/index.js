'use strict';

/**
 * Server entry point.
 *
 * Binds 0.0.0.0 so Android phones on the same Wi-Fi can reach the API through
 * the laptop's LAN IPv4 address (a phone cannot use "localhost").
 */

require('dotenv').config();

const { createApp } = require('./app');
const { pool, closePool } = require('./src/db');
const logger = require('./src/logger');

/**
 * Resolves the listening port.
 *
 * `PORT=0` makes Node pick a random free port, which is useless for a phone or
 * the dashboard (they connect to a fixed 3000). Anything that is not a real TCP
 * port falls back to the documented default instead of starting somewhere
 * unpredictable.
 */
function resolvePort(raw) {
  const parsed = Number(raw);
  if (Number.isInteger(parsed) && parsed >= 1 && parsed <= 65535) return parsed;
  if (raw !== undefined && raw !== '') {
    console.warn(`[WARN] PORT="${raw}" is not a usable TCP port; falling back to 3000`);
  }
  return 3000;
}

const PORT = resolvePort(process.env.PORT);
const HOST = process.env.HOST || '0.0.0.0';

const app = createApp({ pool });

const server = app.listen(PORT, HOST, () => {
  console.log(`Server running on port ${PORT}`);
  console.log(`Listening on ${HOST}:${PORT} (LAN phones: http://<laptop-IPv4>:${PORT}/)`);
  console.log(`Database: ${process.env.PGDATABASE || 'meshdb'}@${process.env.PGHOST || 'localhost'}`);
});

server.on('error', (error) => {
  if (error.code === 'EADDRINUSE') {
    logger.error(`[FATAL] port ${PORT} is already in use -- stop the other process or set PORT`);
  } else {
    logger.error('[FATAL] server error', error);
  }
  process.exitCode = 1;
});

/** Check the database once at startup so a bad .env is visible immediately. */
pool
  .query('SELECT 1')
  .then(() => logger.info('[DB] connection OK'))
  .catch((error) => {
    logger.error('[DB] connection FAILED -- API calls will return 500 until this is fixed', error);
  });

let shuttingDown = false;

async function shutdown(signal) {
  if (shuttingDown) return;
  shuttingDown = true;
  logger.info(`[SHUTDOWN] ${signal} received, closing server`);

  const forceExit = setTimeout(() => {
    logger.error('[SHUTDOWN] forced exit after 10s');
    process.exit(1);
  }, 10_000);
  forceExit.unref();

  server.close(async () => {
    try {
      await closePool();
      logger.info('[SHUTDOWN] database pool closed');
      process.exit(0);
    } catch (error) {
      logger.error('[SHUTDOWN] closing the pool failed', error);
      process.exit(1);
    }
  });
}

process.on('SIGINT', () => shutdown('SIGINT'));
process.on('SIGTERM', () => shutdown('SIGTERM'));

module.exports = { server };
