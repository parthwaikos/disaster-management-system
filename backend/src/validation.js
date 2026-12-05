'use strict';

/**
 * Validation for every value that enters the backend.
 *
 * Functions return `{ valid, errors }` instead of throwing so routes can decide
 * the HTTP status and include per-message detail in the response. Invalid input
 * is never coerced to a default: a phone sending urgency 9 gets a 400, not a
 * silent 5.
 */

/** Largest millisecond timestamp that survives a round trip through a JS Number. */
const MAX_SAFE_TIMESTAMP = Number.MAX_SAFE_INTEGER;

const LIMITS = Object.freeze({
  id: 128,
  description: 2000,
  originDeviceId: 200,
});

const TYPES = Object.freeze(['NEED', 'RESOURCE']);
const STATUSES = Object.freeze(['OPEN', 'RESOLVED']);
const URGENCY_MIN = 1;
const URGENCY_MAX = 5;

const isPlainObject = (value) =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const has = (object, key) => Object.prototype.hasOwnProperty.call(object, key);

/**
 * Validates one Message object against API_CONTRACT.md section 1.
 * @param {unknown} value
 * @param {string} [path] dotted path used in error messages (messages[3].id)
 * @returns {{ valid: boolean, errors: string[] }}
 */
function validateMessage(value, path = 'message') {
  const errors = [];

  if (!isPlainObject(value)) {
    return { valid: false, errors: [`${path} must be a plain object`] };
  }

  if (typeof value.id !== 'string' || value.id.trim() === '') {
    errors.push(`${path}.id must be a non-empty string`);
  } else if (value.id.length > LIMITS.id) {
    errors.push(`${path}.id must be at most ${LIMITS.id} characters`);
  }

  if (!TYPES.includes(value.type)) {
    errors.push(`${path}.type must be one of ${TYPES.join(', ')}`);
  }

  if (
    typeof value.urgency !== 'number' ||
    !Number.isInteger(value.urgency) ||
    value.urgency < URGENCY_MIN ||
    value.urgency > URGENCY_MAX
  ) {
    errors.push(
      `${path}.urgency must be an integer between ${URGENCY_MIN} and ${URGENCY_MAX}`
    );
  }

  if (typeof value.description !== 'string' || value.description.length === 0) {
    errors.push(`${path}.description must be a non-empty string`);
  } else if (value.description.length > LIMITS.description) {
    errors.push(`${path}.description must be at most ${LIMITS.description} characters`);
  }

  if (typeof value.latitude !== 'number' || !Number.isFinite(value.latitude)) {
    errors.push(`${path}.latitude must be a finite number`);
  } else if (value.latitude < -90 || value.latitude > 90) {
    errors.push(`${path}.latitude must be between -90 and 90`);
  }

  if (typeof value.longitude !== 'number' || !Number.isFinite(value.longitude)) {
    errors.push(`${path}.longitude must be a finite number`);
  } else if (value.longitude < -180 || value.longitude > 180) {
    errors.push(`${path}.longitude must be between -180 and 180`);
  }

  if (
    typeof value.timestamp !== 'number' ||
    !Number.isInteger(value.timestamp) ||
    value.timestamp < 0 ||
    value.timestamp > MAX_SAFE_TIMESTAMP
  ) {
    errors.push(
      `${path}.timestamp must be a non-negative integer in epoch milliseconds ` +
        `(at most ${MAX_SAFE_TIMESTAMP})`
    );
  }

  if (typeof value.originDeviceId !== 'string' || value.originDeviceId.trim() === '') {
    errors.push(`${path}.originDeviceId must be a non-empty string`);
  } else if (value.originDeviceId.length > LIMITS.originDeviceId) {
    errors.push(`${path}.originDeviceId must be at most ${LIMITS.originDeviceId} characters`);
  }

  if (!STATUSES.includes(value.status)) {
    errors.push(`${path}.status must be one of ${STATUSES.join(', ')}`);
  }

  return { valid: errors.length === 0, errors };
}

/**
 * Validates the `POST /api/sync` body: `{ messages: Message[] }`.
 * Extra top-level fields are ignored (forward compatibility).
 * @returns {{ valid: boolean, errors: string[], messages: unknown[] }}
 */
function validateSyncBody(body) {
  if (!isPlainObject(body)) {
    return {
      valid: false,
      errors: ['request body must be a JSON object containing a "messages" array'],
      messages: [],
    };
  }

  if (!Array.isArray(body.messages)) {
    return {
      valid: false,
      errors: ['request body must contain a "messages" array'],
      messages: [],
    };
  }

  const errors = [];
  body.messages.forEach((message, index) => {
    errors.push(...validateMessage(message, `messages[${index}]`).errors);
  });

  return { valid: errors.length === 0, errors, messages: body.messages };
}

/**
 * Validates `GET /api/messages` query parameters.
 * `urgency` is a minimum threshold; `status` is an exact match.
 * @returns {{ valid: boolean, errors: string[], filters: { status?: string, urgency?: number } }}
 */
function validateListFilters(query) {
  const source = query || {};
  const errors = [];
  const filters = {};

  if (has(source, 'status') && source.status !== undefined) {
    if (Array.isArray(source.status) || !STATUSES.includes(source.status)) {
      errors.push(`status must be one of ${STATUSES.join(', ')}`);
    } else {
      filters.status = source.status;
    }
  }

  if (has(source, 'urgency') && source.urgency !== undefined) {
    const raw = source.urgency;
    const text = typeof raw === 'number' ? String(raw) : raw;

    if (
      Array.isArray(raw) ||
      typeof text !== 'string' ||
      !/^\d+$/.test(text) ||
      Number(text) < URGENCY_MIN ||
      Number(text) > URGENCY_MAX
    ) {
      errors.push(`urgency must be an integer between ${URGENCY_MIN} and ${URGENCY_MAX}`);
    } else {
      filters.urgency = Number(text);
    }
  }

  return { valid: errors.length === 0, errors, filters };
}

/**
 * Validates the dashboard's `PATCH /api/messages/:id` body.
 *
 * The dashboard's operator vocabulary (INCOMING / DISPATCHED / ON SCENE /
 * RESCUED) is wider than the stored contract (OPEN / RESOLVED). The dashboard
 * translates before sending, so anything else is a caller bug and is rejected
 * rather than coerced to a default.
 *
 * @returns {{ valid: boolean, errors: string[], status?: string }}
 */
function validateStatusUpdate(body) {
  if (!isPlainObject(body)) {
    return { valid: false, errors: ['request body must be a JSON object'] };
  }

  if (!STATUSES.includes(body.status)) {
    return { valid: false, errors: [`status must be one of ${STATUSES.join(', ')}`] };
  }

  return { valid: true, errors: [], status: body.status };
}

module.exports = {
  MAX_SAFE_TIMESTAMP,
  LIMITS,
  TYPES,
  STATUSES,
  URGENCY_MIN,
  URGENCY_MAX,
  validateMessage,
  validateSyncBody,
  validateListFilters,
  validateStatusUpdate,
};
