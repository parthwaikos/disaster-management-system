'use strict';

/**
 * PostgreSQL store: the production path. It is a thin adapter over the existing
 * service functions (transactions, advisory locks, LWW merge), exposed through
 * the same interface as the SQLite fallback so routes do not depend on which
 * engine is behind them.
 */

const {
  storeMessage,
  syncMessages,
  listMessages,
  updateStatus,
} = require('../services/messageService');

/**
 * @param {import('pg').Pool} pool
 */
function createPgStore(pool) {
  return {
    kind: 'postgres',
    description: `${process.env.PGDATABASE || 'meshdb'}@${process.env.PGHOST || 'localhost'}`,

    async upsert(message) {
      return storeMessage(pool, message);
    },

    async sync(messages) {
      return syncMessages(pool, messages);
    },

    async list(filters) {
      return listMessages(pool, filters);
    },

    async updateStatus(id, status) {
      return updateStatus(pool, id, status);
    },

    async count() {
      const { rows } = await pool.query('SELECT count(*)::int AS n FROM messages');
      return rows[0].n;
    },

    async ping() {
      await pool.query('SELECT 1');
      return true;
    },

    async close() {
      await pool.end();
    },
  };
}

module.exports = { createPgStore };
