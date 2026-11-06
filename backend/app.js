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
const logger = require('./src/logger');

const JSON_BODY_LIMIT = '2mb';

/**
 * @param {{ pool: import('pg').Pool }} options
 * @returns {import('express').Express}
 */
function createApp({ pool } = {}) {
  if (!pool) {
    throw new Error('createApp({ pool }) requires a PostgreSQL pool');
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

  /* ----------------------------------------------------------------- API */

  app.use('/api', createMessageRouter(pool));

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
