'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');

const {
  validateMessage,
  validateSyncBody,
  validateListFilters,
  validateStatusUpdate,
  MAX_SAFE_TIMESTAMP,
} = require('../src/validation');

const fixture = require('./fixtures/messages.json').messages[0];
const make = (overrides = {}) => ({ ...fixture, ...overrides });

const expectInvalid = (value, matcher, label) => {
  const result = validateMessage(value);
  assert.equal(result.valid, false, `${label} should be invalid`);
  assert.ok(result.errors.length > 0, `${label} should explain why`);
  if (matcher) {
    assert.ok(
      result.errors.some((error) => matcher.test(error)),
      `${label}: expected an error matching ${matcher}, got ${JSON.stringify(result.errors)}`
    );
  }
};

const expectValid = (value, label) => {
  const result = validateMessage(value);
  assert.deepEqual(result.errors, [], `${label} should be valid: ${JSON.stringify(result.errors)}`);
  assert.equal(result.valid, true, `${label} should be valid`);
};

test('validation: a complete contract message is valid', () => {
  expectValid(make(), 'fixture message');
  for (const message of require('./fixtures/messages.json').messages) {
    expectValid(message, `fixture ${message.id}`);
  }
});

test('validation: unknown extra fields are ignored for forward compatibility', () => {
  expectValid(make({ hopCount: 3, checksum: 'abc' }), 'message with extra fields');
});

test('validation: boundary values are accepted', () => {
  expectValid(make({ urgency: 1 }), 'urgency 1');
  expectValid(make({ urgency: 5 }), 'urgency 5');
  expectValid(make({ latitude: 90, longitude: 180 }), 'max coordinates');
  expectValid(make({ latitude: -90, longitude: -180 }), 'min coordinates');
  expectValid(make({ timestamp: 0 }), 'timestamp 0');
  expectValid(make({ timestamp: MAX_SAFE_TIMESTAMP }), 'max safe timestamp');
  expectValid(make({ description: 'x'.repeat(2000) }), 'description at limit');
});

test('validation: id is required and bounded', () => {
  expectInvalid(make({ id: undefined }), /id/i, 'missing id');
  expectInvalid(make({ id: '' }), /id/i, 'empty id');
  expectInvalid(make({ id: 123 }), /id/i, 'numeric id');
  expectInvalid(make({ id: 'x'.repeat(129) }), /id/i, 'oversized id');
});

test('validation: type must be NEED or RESOURCE exactly', () => {
  expectInvalid(make({ type: 'need' }), /type/i, 'lowercase type');
  expectInvalid(make({ type: 'OTHER' }), /type/i, 'unknown type');
  expectInvalid(make({ type: undefined }), /type/i, 'missing type');
});

test('validation: urgency is an integer 1..5', () => {
  expectInvalid(make({ urgency: 0 }), /urgency/i, 'urgency 0');
  expectInvalid(make({ urgency: 6 }), /urgency/i, 'urgency 6');
  expectInvalid(make({ urgency: 2.5 }), /urgency/i, 'fractional urgency');
  expectInvalid(make({ urgency: '5' }), /urgency/i, 'string urgency');
  expectInvalid(make({ urgency: null }), /urgency/i, 'null urgency');
  expectInvalid(make({ urgency: undefined }), /urgency/i, 'missing urgency');
});

test('validation: description is required text within the size limit', () => {
  expectInvalid(make({ description: undefined }), /description/i, 'missing description');
  expectInvalid(make({ description: null }), /description/i, 'null description');
  expectInvalid(make({ description: '' }), /description/i, 'empty description');
  expectInvalid(make({ description: 42 }), /description/i, 'numeric description');
  expectInvalid(make({ description: 'x'.repeat(2001) }), /description/i, 'oversized description');
});

test('validation: latitude and longitude must be finite and in range', () => {
  expectInvalid(make({ latitude: 90.0001 }), /latitude/i, 'latitude too high');
  expectInvalid(make({ latitude: -90.0001 }), /latitude/i, 'latitude too low');
  expectInvalid(make({ latitude: Number.NaN }), /latitude/i, 'NaN latitude');
  expectInvalid(make({ latitude: Number.POSITIVE_INFINITY }), /latitude/i, 'infinite latitude');
  expectInvalid(make({ latitude: '18.5' }), /latitude/i, 'string latitude');
  expectInvalid(make({ latitude: null }), /latitude/i, 'null latitude');
  expectInvalid(make({ longitude: 180.0001 }), /longitude/i, 'longitude too high');
  expectInvalid(make({ longitude: -180.0001 }), /longitude/i, 'longitude too low');
  expectInvalid(make({ longitude: Number.NaN }), /longitude/i, 'NaN longitude');
  expectInvalid(make({ longitude: undefined }), /longitude/i, 'missing longitude');
});

test('validation: timestamp is a non-negative safe integer in milliseconds', () => {
  expectInvalid(make({ timestamp: -1 }), /timestamp/i, 'negative timestamp');
  expectInvalid(make({ timestamp: 1.5 }), /timestamp/i, 'fractional timestamp');
  expectInvalid(make({ timestamp: '1790000000000' }), /timestamp/i, 'string timestamp');
  expectInvalid(make({ timestamp: MAX_SAFE_TIMESTAMP + 1 }), /timestamp/i, 'unsafe timestamp');
  expectInvalid(make({ timestamp: null }), /timestamp/i, 'null timestamp');
  expectInvalid(make({ timestamp: undefined }), /timestamp/i, 'missing timestamp');
});

test('validation: status must be OPEN or RESOLVED exactly', () => {
  expectInvalid(make({ status: 'open' }), /status/i, 'lowercase status');
  expectInvalid(make({ status: 'CLOSED' }), /status/i, 'unknown status');
  expectInvalid(make({ status: undefined }), /status/i, 'missing status');
});

test('validation: originDeviceId is required text', () => {
  expectInvalid(make({ originDeviceId: undefined }), /originDeviceId/i, 'missing device id');
  expectInvalid(make({ originDeviceId: '' }), /originDeviceId/i, 'empty device id');
  expectInvalid(make({ originDeviceId: 7 }), /originDeviceId/i, 'numeric device id');
  expectInvalid(make({ originDeviceId: 'x'.repeat(201) }), /originDeviceId/i, 'oversized device id');
});

test('validation: a message must be a plain object', () => {
  expectInvalid(null, /object/i, 'null message');
  expectInvalid(undefined, /object/i, 'undefined message');
  expectInvalid([], /object/i, 'array message');
  expectInvalid('message', /object/i, 'string message');
  expectInvalid(7, /object/i, 'number message');
});

test('validation: sync body requires a messages array', () => {
  assert.equal(validateSyncBody({ messages: [] }).valid, true);
  assert.equal(validateSyncBody({ messages: [make()] }).valid, true);

  for (const body of [{}, { messages: null }, { messages: {} }, { messages: 'x' }, null, [], undefined]) {
    const result = validateSyncBody(body);
    assert.equal(result.valid, false, `${JSON.stringify(body)} must be rejected`);
    assert.ok(result.errors.some((error) => /messages/i.test(error)));
  }
});

test('validation: sync body reports which member is invalid', () => {
  const result = validateSyncBody({ messages: [make(), make({ id: 'ok' }), make({ urgency: 9 })] });
  assert.equal(result.valid, false);
  assert.ok(
    result.errors.some((error) => /messages\[2\]/.test(error) && /urgency/i.test(error)),
    `expected messages[2] to be named, got ${JSON.stringify(result.errors)}`
  );
});

test('validation: list filters accept the dashboard values', () => {
  assert.deepEqual(validateListFilters({}), { valid: true, errors: [], filters: {} });
  assert.deepEqual(validateListFilters({ status: 'OPEN' }).filters, { status: 'OPEN' });
  assert.deepEqual(validateListFilters({ status: 'RESOLVED' }).filters, { status: 'RESOLVED' });
  assert.deepEqual(validateListFilters({ urgency: '4' }).filters, { urgency: 4 });
  assert.deepEqual(validateListFilters({ status: 'OPEN', urgency: '4' }).filters, {
    status: 'OPEN',
    urgency: 4,
  });
  assert.equal(validateListFilters({ someOtherParam: 'x' }).valid, true, 'unknown params are ignored');
});

test('validation: invalid list filters are rejected', () => {
  const invalid = [
    { status: 'open' },
    { status: 'CLOSED' },
    { status: '' },
    { status: ['OPEN', 'RESOLVED'] },
    { urgency: '' },
    { urgency: 'abc' },
    { urgency: '0' },
    { urgency: '6' },
    { urgency: '4.5' },
    { urgency: ['4', '5'] },
    { status: 'OPEN', urgency: '-3' },
  ];

  for (const query of invalid) {
    const result = validateListFilters(query);
    assert.equal(result.valid, false, `${JSON.stringify(query)} must be rejected`);
    assert.ok(result.errors.length > 0);
  }
});

test('validation: a status update accepts the two contract statuses', () => {
  for (const status of ['OPEN', 'RESOLVED']) {
    const result = validateStatusUpdate({ status });
    assert.equal(result.valid, true, `${status} must be accepted`);
    assert.deepEqual(result.errors, []);
    assert.equal(result.status, status);
  }
});

test('validation: a status update rejects anything else', () => {
  const invalid = [
    undefined,
    null,
    'OPEN',
    [],
    {},
    { status: 'open' },
    { status: 'RESCUED' },
    { status: 'DISPATCHED' },
    { status: '' },
    { status: 1 },
  ];

  for (const body of invalid) {
    const result = validateStatusUpdate(body);
    assert.equal(result.valid, false, `${JSON.stringify(body)} must be rejected`);
    assert.ok(result.errors.length > 0);
  }
});
