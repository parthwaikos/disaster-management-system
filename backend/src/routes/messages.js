'use strict';

/**
 * The required endpoints. No other routes exist.
 *
 *   GET   /                    health string
 *   GET   /api/health          storage + readiness probe (app "Test connection")
 *   POST  /api/messages        insert or merge one report
 *   POST  /api/sync            bulk upload from the Android app
 *   GET   /api/messages        dashboard read path
 *   PATCH /api/messages/:id    dashboard status write (OPEN / RESOLVED)
 */

const express = require('express');

const {
  LIMITS,
  validateMessage,
  validateSyncBody,
  validateListFilters,
  validateStatusUpdate,
} = require('../validation');
const logger = require('../logger');

/** Forwards rejected promises to the centralized error handler (Express 4). */
const asyncHandler = (handler) => (req, res, next) =>
  Promise.resolve(handler(req, res, next)).catch(next);

/**
 * @param {{ kind: string, upsert: Function, sync: Function, list: Function,
 *           updateStatus: Function }} store storage engine (PostgreSQL or SQLite)
 * @returns {import('express').Router}
 */
function createMessageRouter(store) {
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

      await store.upsert(req.body);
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

      const result = await store.sync(messages);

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

      const messages = await store.list(filters);
      // Person 4 expects a top-level array, never a wrapper object.
      return res.status(200).json(messages);
    })
  );

  /* -------------------------------------------------- dashboard status write */

  router.patch(
    '/messages/:id',
    asyncHandler(async (req, res) => {
      const id = req.params.id;

      if (typeof id !== 'string' || id.trim() === '' || id.length > LIMITS.id) {
        return res.status(400).json({ success: false, error: 'Invalid message id' });
      }

      const { valid, errors, status } = validateStatusUpdate(req.body);

      if (!valid) {
        return res.status(400).json({
          success: false,
          error: 'Invalid status update',
          details: errors,
        });
      }

      const message = await store.updateStatus(id, status);

      if (!message) {
        // A report the phones have not uploaded yet is not an error the
        // dashboard can fix, so it must not invent a row here.
        return res.status(404).json({ success: false, error: 'Message not found' });
      }

      logger.info(`PATCH: ${id} -> ${status}`);

      return res.status(200).json({ success: true, message });
    })
  );

  return router;
}

module.exports = { createMessageRouter };
