'use strict';

/**
 * The four required endpoints. No other routes exist.
 *
 *   GET  /            health string
 *   POST /api/messages insert or merge one report
 *   POST /api/sync     bulk upload from the Android app
 *   GET  /api/messages dashboard read path
 */

const express = require('express');

const { validateMessage, validateSyncBody, validateListFilters } = require('../validation');
const {
  storeMessage,
  syncMessages,
  listMessages,
} = require('../services/messageService');
const logger = require('../logger');

/** Forwards rejected promises to the centralized error handler (Express 4). */
const asyncHandler = (handler) => (req, res, next) =>
  Promise.resolve(handler(req, res, next)).catch(next);

/**
 * @param {import('pg').Pool} pool
 * @returns {import('express').Router}
 */
function createMessageRouter(pool) {
  const router = express.Router();

  /* ------------------------------------------------------ insert one report */

  router.post(
    '/messages',
    asyncHandler(async (req, res) => {
      const { valid, errors } = validateMessage(req.body);

      if (!valid) {
        return res.status(400).json({
          success: false,
          error: 'Invalid message',
          details: errors,
        });
      }

      await storeMessage(pool, req.body);
      return res.status(200).json({ success: true });
    })
  );

  /* ------------------------------------------------------- bulk upload */

  router.post(
    '/sync',
    asyncHandler(async (req, res) => {
      const structural = !req.body || !Array.isArray(req.body.messages);
      const { valid, errors, messages } = validateSyncBody(req.body);

      if (!valid) {
        return res.status(400).json({
          success: false,
          error: structural ? 'Invalid sync request' : 'Invalid message in batch',
          details: errors,
        });
      }

      const result = await syncMessages(pool, messages);

      logger.info(`SYNC: received ${result.count} messages`);
      logger.info(
        `SYNC: inserted ${result.inserted}, updated ${result.updated}, unchanged ${result.unchanged}`
      );

      return res.status(200).json({
        success: true,
        count: result.count,
        upserted: result.upserted,
      });
    })
  );

  /* ------------------------------------------------------- dashboard read */

  router.get(
    '/messages',
    asyncHandler(async (req, res) => {
      const { valid, errors, filters } = validateListFilters(req.query);

      if (!valid) {
        return res.status(400).json({
          success: false,
          error: 'Invalid query parameter',
          details: errors,
        });
      }

      const messages = await listMessages(pool, filters);
      // Person 4 expects a top-level array, never a wrapper object.
      return res.status(200).json(messages);
    })
  );

  return router;
}

module.exports = { createMessageRouter };
