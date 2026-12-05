'use strict';

/**
 * Express application factory.
 *
 * The app is created here but never listens: index.js starts it and tests import
 * it with their own pool. Importing this module must have no side effects.
 */

const express = require('express');
const cors = require('cors');

const { createMessageRouter } = require('./src/routes/messages');
const { createPgStore } = require('./src/store/pgStore');
const logger = require('./src/logger');

const JSON_BODY_LIMIT = '2mb';

/**
 * Accepts either a ready store ({ store }) or a raw pg pool ({ pool }), which is
 * wrapped in the PostgreSQL store. Tests pass a pool; index.js passes a store
 * that may be PostgreSQL or the embedded SQLite fallback.
 *
 * @param {{ store?: object, pool?: import('pg').Pool }} options
 * @returns {import('express').Express}
 */
function createApp({ store, pool } = {}) {
  const activeStore = store || (pool ? createPgStore(pool) : null);

  if (!activeStore) {
    throw new Error('createApp({ store }) or createApp({ pool }) requires a storage engine');
  }

  const app = express();
  app.disable('x-powered-by');

  // The dashboard runs on :3001 and is served from a different origin. CORS is
  // intentionally open: this backend has no authentication (documented scope
  // limitation) and only serves the team's LAN during the demo.
  app.use(cors());

  // 2 MB limit: rejects an accidental dump of the whole phone database with 413.
  app.use(express.json({ limit: JSON_BODY_LIMIT }));

  /* --------------------------------------------------------------- health */

  app.get('/', (req, res) => {
    res.type('text/plain').send('Mesh backend running');
  });

  /**
   * The app's "Test connection" button uses this: it proves the API and the
   * database are both reachable, not just that a server is listening.
   */
  app.get('/api/health', async (req, res) => {
    try {
      await activeStore.ping();
      const stored = await activeStore.count();
      return res.json({
        success: true,
        status: 'ok',
        store: activeStore.kind,
        storedMessages: stored,
        time: new Date().toISOString(),
      });
    } catch (error) {
      logger.error('[ERROR] health check failed', error);
      return res
        .status(503)
        .json({ success: false, status: 'degraded', store: activeStore.kind });
    }
  });

  /* ----------------------------------------------------------------- API */

  app.use('/api', createMessageRouter(activeStore));

  /* ------------------------------------------------------- unknown routes */

  app.use((req, res) => {
    res.status(404).json({ success: false, error: 'Not found' });
  });

  /* -------------------------------------------------- centralized errors */

  // eslint-disable-next-line no-unused-vars -- Express identifies error middleware by arity
  app.use((error, req, res, next) => {
    if (res.headersSent) return next(error);

    let status = error.status || error.statusCode || 500;
    let message = 'Server error';

    if (error.type === 'entity.parse.failed') {
      // Malformed JSON: the body may contain anything, so do not echo it.
      status = 400;
      message = 'Malformed JSON body';
    } else if (error.type === 'entity.too.large') {
      status = 413;
      message = `Request body too large (limit ${JSON_BODY_LIMIT})`;
    } else if (status === 400) {
      message = 'Bad request';
    }

    if (status >= 500) {
      // Database internals go to the server log only, never to the phone or browser.
      logger.error('[ERROR] request failed', error);
    }

    return res.status(status).json({ success: false, error: message });
  });

  return app;
}

module.exports = { createApp, JSON_BODY_LIMIT };
