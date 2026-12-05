'use strict';

/**
 * Concise operational logging.
 *
 * Deliberately never logs message descriptions or coordinates: emergency
 * reports can contain personal details, and the demo output only needs counts.
 */

const silent = process.env.NODE_ENV === 'test';

function info(message) {
  if (!silent) console.log(message);
}

function error(message, cause) {
  const detail = cause && cause.message ? `: ${cause.message}` : '';
  console.error(`${message}${detail}`);
}

function warn(message) {
  if (!silent) console.warn(message);
}

module.exports = { info, warn, error };
