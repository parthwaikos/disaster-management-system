'use strict';

/**
 * Embedded SQLite store tests.
 *
 * These run on any machine -- no PostgreSQL, no credentials -- and cover the
 * full HTTP surface against the fallback engine, so "the backend works" is
 * verifiable on a fresh laptop.
 */

process.env.NODE_ENV = 'test';

const test = require('node:test');
const assert = require('node:assert/strict');
const request = require('supertest');

const { createApp } = require('../app');
const { createSqliteStore } = require('../src/store/sqliteStore');
const fixtures = require('./fixtures/messages.json').messages;

const [first, second, third] = fixtures;

let store;
let app;

// One app for the file. Each test uses its own report ids, so tests do not
// depend on each other's leftovers.
test.before(() => {
  store = createSqliteStore({ file: ':memory:' });
  app = createApp({ store });
});

test.after(async () => {
  await store.close();
});

/* --------------------------------------------------------------- health */

test('SQLITE-01 GET /api/health reports the store engine', async () => {
  const response = await request(app).get('/api/health').expect(200);
  assert.equal(response.body.success, true);
  assert.equal(response.body.store, 'sqlite');
  assert.equal(typeof response.body.storedMessages, 'number');
});

/* ----------------------------------------------------------- upload path */

test('SQLITE-02 POST /api/sync inserts a batch', async () => {
  const response = await request(app)
    .post('/api/sync')
    .send({ messages: [first, second] })
    .expect(200);

  assert.equal(response.body.success, true);
  assert.equal(response.body.count, 2);
  assert.equal(response.body.upserted, 2);
});

test('SQLITE-03 GET /api/messages returns camelCase reports in priority order', async () => {
  const response = await request(app).get('/api/messages').expect(200);

  assert.ok(Array.isArray(response.body), 'top-level array');
  assert.equal(response.body[0].id, first.id, 'urgency 5 sorts first');
  assert.equal(typeof response.body[0].timestamp, 'number');
  assert.equal(response.body[0].originDeviceId, first.originDeviceId);
});

test('SQLITE-04 repeated sync is idempotent', async () => {
  const response = await request(app)
    .post('/api/sync')
    .send({ messages: [first, second] })
    .expect(200);

  assert.equal(response.body.upserted, 0);
});

test('SQLITE-05 a newer record replaces the stored one', async () => {
  const id = 'sqlite_newer';
  await request(app)
    .post('/api/messages')
    .send({ ...first, id, timestamp: first.timestamp + 10_000, status: 'OPEN' })
    .expect(200);

  await request(app)
    .post('/api/messages')
    .send({ ...first, id, timestamp: first.timestamp + 20_000, status: 'RESOLVED', description: 'resolved' })
    .expect(200);

  const response = await request(app).get(`/api/messages?status=RESOLVED`).expect(200);
  const stored = response.body.find((message) => message.id === id);
  assert.equal(stored.description, 'resolved');
});

test('SQLITE-06 an older record cannot overwrite the newer stored one', async () => {
  const id = 'sqlite_older';
  await request(app)
    .post('/api/messages')
    .send({ ...first, id, timestamp: first.timestamp + 20_000, status: 'RESOLVED' })
    .expect(200);

  await request(app)
    .post('/api/messages')
    .send({ ...first, id, timestamp: first.timestamp + 1000, status: 'OPEN' })
    .expect(200);

  const response = await request(app).get('/api/messages').expect(200);
  const stored = response.body.find((message) => message.id === id);
  assert.equal(stored.status, 'RESOLVED');
});

/* -------------------------------------------------------------- invalid */

test('SQLITE-07 an invalid batch member rejects the whole batch', async () => {
  const before = (await request(app).get('/api/messages').expect(200)).body.length;

  const response = await request(app)
    .post('/api/sync')
    .send({
      messages: [
        { ...third, id: 'sqlite_batch_ok' },
        { ...third, id: 'sqlite_batch_bad', urgency: 99 },
      ],
    })
    .expect(400);

  assert.equal(response.body.success, false);
  const after = (await request(app).get('/api/messages').expect(200)).body.length;
  assert.equal(after, before, 'a failed batch must not write any row');
});

/* --------------------------------------------------------- dashboard PATCH */

test('SQLITE-08 PATCH resolves a report and 404s an unknown id', async () => {
  const id = 'sqlite_patch';
  await request(app).post('/api/messages').send({ ...second, id }).expect(200);

  const resolved = await request(app)
    .patch(`/api/messages/${id}`)
    .send({ status: 'RESOLVED' })
    .expect(200);

  assert.equal(resolved.body.message.status, 'RESOLVED');

  await request(app).patch('/api/messages/sqlite_missing').send({ status: 'RESOLVED' }).expect(404);
});

test('SQLITE-09 invalid PATCH body is rejected', async () => {
  const id = 'sqlite_patch_invalid';
  await request(app).post('/api/messages').send({ ...second, id }).expect(200);

  await request(app).patch(`/api/messages/${id}`).send({ status: 'DISPATCHED' }).expect(400);

  const response = await request(app).get('/api/messages').expect(200);
  const stored = response.body.find((message) => message.id === id);
  assert.equal(stored.status, second.status);
});

/* ---------------------------------------------------------------- filters */

test('SQLITE-10 status and urgency filters work on the fallback store', async () => {
  const openCritical = { ...second, id: 'sqlite_filter_critical', urgency: 5, status: 'OPEN' };
  const openLow = { ...second, id: 'sqlite_filter_low', urgency: 1, status: 'OPEN' };
  const resolvedHigh = { ...second, id: 'sqlite_filter_resolved', urgency: 4, status: 'RESOLVED' };

  await request(app)
    .post('/api/sync')
    .send({ messages: [openCritical, openLow, resolvedHigh] })
    .expect(200);

  const critical = await request(app).get('/api/messages?status=OPEN&urgency=4').expect(200);
  const ids = critical.body.map((message) => message.id);
  assert.ok(ids.includes('sqlite_filter_critical'), `expected critical report, got ${ids}`);
  assert.ok(!ids.includes('sqlite_filter_low'), 'urgency 1 must not pass a >= 4 filter');
  assert.ok(
    critical.body.every((message) => message.urgency >= 4 && message.status === 'OPEN'),
    'every filtered row must satisfy both conditions'
  );

  const resolved = await request(app).get('/api/messages?status=RESOLVED').expect(200);
  assert.ok(resolved.body.every((message) => message.status === 'RESOLVED'));
});
