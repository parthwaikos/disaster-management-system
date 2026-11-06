'use strict';

/**
 * The only place where the JSON (camelCase) representation and the SQL
 * (snake_case) representation meet.
 *
 * JSON: originDeviceId
 * SQL:  origin_device_id
 *
 * Person 4 must never see a snake_case key, and the SQL layer must never see a
 * camelCase column name.
 */

/** Column list for SELECT statements, in contract order. */
const TO_JSON_COLUMNS =
  'id, type, urgency, description, latitude, longitude, timestamp, origin_device_id, status';

/**
 * Message (wire format) -> messages row.
 * @param {object} message validated message
 */
function toRow(message) {
  return {
    id: message.id,
    type: message.type,
    urgency: message.urgency,
    description: message.description,
    latitude: message.latitude,
    longitude: message.longitude,
    timestamp: message.timestamp,
    origin_device_id: message.originDeviceId,
    status: message.status,
  };
}

/**
 * messages row -> Message (wire format).
 *
 * `pg` returns BIGINT as a string to avoid precision loss. Millisecond
 * timestamps are well inside the safe-integer range, so the conversion is
 * checked rather than assumed: a value that cannot be represented exactly
 * throws instead of being silently rounded.
 *
 * @param {object} row
 * @returns {object} camelCase message
 */
function toJson(row) {
  const timestamp = Number(row.timestamp);

  if (!Number.isSafeInteger(timestamp)) {
    throw new Error(
      `timestamp ${row.timestamp} cannot be represented as a JavaScript safe integer; ` +
        'refusing to return a lossy value'
    );
  }

  return {
    id: row.id,
    type: row.type,
    urgency: Number(row.urgency),
    description: row.description,
    latitude: Number(row.latitude),
    longitude: Number(row.longitude),
    timestamp,
    originDeviceId: row.origin_device_id,
    status: row.status,
  };
}

module.exports = { TO_JSON_COLUMNS, toRow, toJson };
