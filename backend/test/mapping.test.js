'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');

const { toRow, toJson, TO_JSON_COLUMNS } = require('../src/mapping');
const fixture = require('./fixtures/messages.json').messages[0];

test('mapping: JSON to SQL row uses snake_case and keeps values', () => {
  assert.deepEqual(toRow(fixture), {
    id: 'msg_001',
    type: 'NEED',
    urgency: 5,
    description: 'Injured people near the school',
    latitude: 18.5204,
    longitude: 73.8567,
    timestamp: 1790000000000,
    origin_device_id: 'device_A',
    status: 'OPEN',
  });
});

test('mapping: SQL row to JSON uses camelCase only', () => {
  const row = {
    id: 'msg_001',
    type: 'NEED',
    urgency: 5,
    description: 'Injured people near the school',
    latitude: 18.5204,
    longitude: 73.8567,
    timestamp: '1790000000000',
    origin_device_id: 'device_A',
    status: 'OPEN',
  };

  const json = toJson(row);
  assert.deepEqual(json, fixture);
  assert.equal(Object.prototype.hasOwnProperty.call(json, 'origin_device_id'), false);
  assert.equal(typeof json.timestamp, 'number', 'BIGINT comes back from pg as a string and must become a number');
});

test('mapping: round trip is lossless', () => {
  for (const message of require('./fixtures/messages.json').messages) {
    assert.deepEqual(toJson(toRow(message)), message);
  }
});

test('mapping: millisecond timestamps survive BIGINT string conversion', () => {
  const now = Date.now();
  assert.equal(toJson({ ...toRow(fixture), timestamp: String(now) }).timestamp, now);
  assert.equal(toJson({ ...toRow(fixture), timestamp: '9007199254740991' }).timestamp, 9007199254740991);
});

test('mapping: unsafe BIGINT timestamps are refused, never silently rounded', () => {
  assert.throws(
    () => toJson({ ...toRow(fixture), timestamp: '9007199254740992' }),
    /safe integer|precision/i
  );
  assert.throws(() => toJson({ ...toRow(fixture), timestamp: 'not-a-number' }), /timestamp|invalid/i);
});

test('mapping: SELECT column list is snake_case and complete', () => {
  assert.equal(
    TO_JSON_COLUMNS,
    'id, type, urgency, description, latitude, longitude, timestamp, origin_device_id, status'
  );
});

test('mapping: numeric columns stay numeric', () => {
  const json = toJson({ ...toRow(fixture), latitude: '18.5204', longitude: '73.8567', urgency: '5' });
  assert.equal(typeof json.latitude, 'number');
  assert.equal(typeof json.longitude, 'number');
  assert.equal(typeof json.urgency, 'number');
});
