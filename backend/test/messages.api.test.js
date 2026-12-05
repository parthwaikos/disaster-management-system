'use strict';

/**
 * API integration tests. These run against a real PostgreSQL test database
 * (meshdb_test), not a mock: the SQL in the service layer is part of what is
 * being verified.
 */

process.env.NODE_ENV = 'test';

const test = require('node:test');
const assert = require('node:assert/strict');
const request = require('supertest');

const { createApp } = require('../app');
const { getTestPool, resetMessages, closeTestPool } = require('./helpers/testDb');

const fixtures = require('./fixtures/messages.json').messages;
const [first, second, third] = fixtures;

let pool;
let app;

test.before(async () => {
  pool = await getTestPool();
  app = createApp({ pool });
});

test.beforeEach(async () => {
  await resetMessages();
});

test.after(async () => {
  await closeTestPool();
});

/* ------------------------------------------------------------------ health */

test('API-01 GET / returns the health string', async () => {
  const response = await request(app).get('/').expect(200);
  assert.equal(response.text, 'Mesh backend running');
});

/* --------------------------------------------------------- insert one report */

test('API-02 POST /api/messages stores a valid report and returns {success:true}', async () => {
  const response = await request(app).post('/api/messages').send(first).expect(200);
  assert.deepEqual(response.body, { success: true });

  const rows = await pool.query('SELECT * FROM messages');
  assert.equal(rows.rowCount, 1);
  assert.equal(rows.rows[0].id, first.id);
  assert.equal(rows.rows[0].origin_device_id, first.originDeviceId);
  assert.equal(rows.rows[0].timestamp, String(first.timestamp));
});

test('API-02b POST /api/messages rejects an invalid report and stores nothing', async () => {
  const response = await request(app)
    .post('/api/messages')
    .send({ ...first, urgency: 9 })
    .expect(400);

  assert.equal(response.body.success, false);
  assert.match(response.body.error, /invalid/i);
  const rows = await pool.query('SELECT count(*)::int AS n FROM messages');
  assert.equal(rows.rows[0].n, 0);
});

/* ------------------------------------------------------------- retrieval */

test('API-03 GET /api/messages returns a top-level array of camelCase reports', async () => {
  await request(app).post('/api/messages').send(first).expect(200);

  const response = await request(app).get('/api/messages').expect(200);
  assert.ok(Array.isArray(response.body), 'response must be an array, not a wrapper object');
  assert.equal(response.body.length, 1);

  const item = response.body[0];
  assert.deepEqual(Object.keys(item).sort(), [
    'description',
    'id',
    'latitude',
    'longitude',
    'originDeviceId',
    'status',
    'timestamp',
    'type',
    'urgency',
  ]);
  assert.deepEqual(item, first);
  assert.equal(typeof item.timestamp, 'number');
  assert.equal(typeof item.latitude, 'number');
  assert.equal(typeof item.urgency, 'number');
});

test('API-03b GET /api/messages on an empty database returns []', async () => {
  const response = await request(app).get('/api/messages').expect(200);
  assert.deepEqual(response.body, []);
});

test('API-03c GET /api/messages orders by urgency desc, then timestamp desc', async () => {
  await request(app).post('/api/messages').send(second).expect(200); // urgency 2
  await request(app).post('/api/messages').send(first).expect(200); // urgency 5
  await request(app)
    .post('/api/messages')
    .send({ ...third, id: 'msg_004', urgency: 5, timestamp: first.timestamp + 1000 })
    .expect(200);

  const response = await request(app).get('/api/messages').expect(200);
  assert.deepEqual(
    response.body.map((m) => m.id),
    ['msg_004', 'msg_001', 'msg_002']
  );
});

/* --------------------------------------------------------------- filters */

async function seedFilters() {
  const urgency2 = { ...second, id: 'f_u2_open', urgency: 2, status: 'OPEN' };
  const urgency4 = { ...second, id: 'f_u4_open', urgency: 4, status: 'OPEN' };
  const urgency5 = { ...second, id: 'f_u5_resolved', urgency: 5, status: 'RESOLVED' };
  const urgency4resolved = { ...second, id: 'f_u4_resolved', urgency: 4, status: 'RESOLVED' };
  for (const message of [urgency2, urgency4, urgency5, urgency4resolved]) {
    await request(app).post('/api/messages').send(message).expect(200);
  }
}

test('API-04 ?status=OPEN returns only open reports', async () => {
  await seedFilters();
  const response = await request(app).get('/api/messages?status=OPEN').expect(200);
  assert.deepEqual(response.body.map((m) => m.id).sort(), ['f_u2_open', 'f_u4_open']);
});

test('API-05 ?status=RESOLVED returns only resolved reports', async () => {
  await seedFilters();
  const response = await request(app).get('/api/messages?status=RESOLVED').expect(200);
  assert.deepEqual(response.body.map((m) => m.id).sort(), ['f_u4_resolved', 'f_u5_resolved']);
});

test('API-06 ?urgency=4 is a minimum threshold (4 and 5)', async () => {
  await seedFilters();
  const response = await request(app).get('/api/messages?urgency=4').expect(200);
  assert.deepEqual(response.body.map((m) => m.urgency).sort(), [4, 4, 5]);
  assert.equal(response.body[0].urgency, 5, 'highest urgency first');
});

test('API-07 combined filters satisfy both conditions', async () => {
  await seedFilters();
  const response = await request(app).get('/api/messages?status=OPEN&urgency=4').expect(200);
  assert.deepEqual(response.body.map((m) => m.id), ['f_u4_open']);
});

test('API-07b critical filter used by the dashboard (?urgency=5)', async () => {
  await seedFilters();
  const response = await request(app).get('/api/messages?urgency=5').expect(200);
  assert.deepEqual(response.body.map((m) => m.id), ['f_u5_resolved']);
});

test('API-07c invalid query parameters are rejected with 400', async () => {
  for (const query of ['status=open', 'status=CLOSED', 'urgency=abc', 'urgency=7', 'urgency=0', 'urgency=']) {
    const response = await request(app).get(`/api/messages?${query}`).expect(400);
    assert.equal(response.body.success, false);
  }
});

/* --------------------------------------------------------- invalid payloads */

test('API-08 invalid type is rejected', async () => {
  const response = await request(app).post('/api/messages').send({ ...first, type: 'HELP' }).expect(400);
  assert.equal(response.body.success, false);
});

test('API-09 invalid urgency is rejected', async () => {
  for (const urgency of [0, 6, 2.5, '5', null]) {
    await request(app).post('/api/messages').send({ ...first, urgency }).expect(400);
  }
});

test('API-10 missing id is rejected', async () => {
  const { id, ...withoutId } = first;
  const response = await request(app).post('/api/messages').send(withoutId).expect(400);
  assert.equal(response.body.success, false);
  assert.match(response.body.error, /invalid/i);
});

test('API-11 invalid coordinates are rejected', async () => {
  for (const coordinates of [{ latitude: 91 }, { latitude: -91 }, { longitude: 181 }, { longitude: -181 }, { latitude: 'x' }]) {
    await request(app).post('/api/messages').send({ ...first, ...coordinates }).expect(400);
  }
});

test('API-12 invalid timestamp is rejected', async () => {
  for (const timestamp of [-1, 1.5, '1790000000000', 9007199254740992]) {
    await request(app).post('/api/messages').send({ ...first, timestamp }).expect(400);
  }
});

test('API-13 missing messages array is rejected', async () => {
  for (const body of [{}, { messages: null }, { messages: {} }, { messages: 'nope' }]) {
    const response = await request(app).post('/api/sync').send(body).expect(400);
    assert.equal(response.body.success, false);
  }
});

test('API-14 malformed JSON returns 400 and the server stays alive', async () => {
  const response = await request(app)
    .post('/api/messages')
    .set('Content-Type', 'application/json')
    .send('{"id": "broken", ')
    .expect(400);

  assert.equal(response.body.success, false);
  await request(app).get('/').expect(200);
  await request(app).get('/api/messages').expect(200);
});

test('API-14b oversized request body returns 413', async () => {
  const huge = JSON.stringify({ ...first, description: 'x'.repeat(2 * 1024 * 1024 + 1024) });
  const response = await request(app)
    .post('/api/messages')
    .set('Content-Type', 'application/json')
    .send(huge)
    .expect(413);

  assert.equal(response.body.success, false);
});

test('API-24 unknown endpoint returns JSON 404, not HTML', async () => {
  const response = await request(app).get('/api/does-not-exist').expect(404);
  assert.equal(response.body.success, false);
  assert.match(response.body.error, /not found/i);
  assert.match(response.headers['content-type'], /json/);
});

/* ------------------------------------------------ merge through single POST */

test('API-17 posting the same id twice does not create a duplicate row', async () => {
  await request(app).post('/api/messages').send(first).expect(200);
  await request(app).post('/api/messages').send(first).expect(200);

  const rows = await pool.query('SELECT count(*)::int AS n FROM messages WHERE id = $1', [first.id]);
  assert.equal(rows.rows[0].n, 1);
});

test('API-18 an older report does not overwrite the stored newer one', async () => {
  const newer = { ...first, timestamp: 1790000005000, status: 'RESOLVED', description: 'resolved now' };
  await request(app).post('/api/messages').send(newer).expect(200);
  await request(app).post('/api/messages').send({ ...first, timestamp: 1790000001000, status: 'OPEN' }).expect(200);

  const response = await request(app).get('/api/messages').expect(200);
  assert.equal(response.body.length, 1);
  assert.equal(response.body[0].status, 'RESOLVED');
  assert.equal(response.body[0].timestamp, 1790000005000);
  assert.equal(response.body[0].description, 'resolved now');
});

test('API-19 a newer report updates the stored row', async () => {
  await request(app).post('/api/messages').send(first).expect(200);
  const newer = { ...first, timestamp: first.timestamp + 1000, urgency: 3, description: 'updated' };
  await request(app).post('/api/messages').send(newer).expect(200);

  const response = await request(app).get('/api/messages').expect(200);
  assert.equal(response.body[0].urgency, 3);
  assert.equal(response.body[0].description, 'updated');
  assert.equal(response.body[0].timestamp, newer.timestamp);
});

test('API-20 equal timestamps follow the agreed tie-break', async () => {
  const open = { ...first, timestamp: 1790000009000, status: 'OPEN', description: 'aaa' };
  const resolved = { ...first, timestamp: 1790000009000, status: 'RESOLVED', description: 'aaa' };

  await request(app).post('/api/messages').send(open).expect(200);
  await request(app).post('/api/messages').send(resolved).expect(200);
  let response = await request(app).get('/api/messages').expect(200);
  assert.equal(response.body[0].status, 'RESOLVED', 'RESOLVED wins an equal-timestamp tie');

  // Reverse order: the answer must not depend on arrival order.
  await resetMessages();
  await request(app).post('/api/messages').send(resolved).expect(200);
  await request(app).post('/api/messages').send(open).expect(200);
  response = await request(app).get('/api/messages').expect(200);
  assert.equal(response.body[0].status, 'RESOLVED');

  // Equal timestamp + equal status: the lexicographically greater description wins.
  await resetMessages();
  await request(app).post('/api/messages').send({ ...first, timestamp: 1790000009000, description: 'aaa' }).expect(200);
  await request(app).post('/api/messages').send({ ...first, timestamp: 1790000009000, description: 'zzz' }).expect(200);
  response = await request(app).get('/api/messages').expect(200);
  assert.equal(response.body[0].description, 'zzz');
});

/* -------------------------------------------------------------- CORS */

test('CORS: the dashboard origin on :3001 is allowed', async () => {
  const response = await request(app)
    .get('/api/messages')
    .set('Origin', 'http://localhost:3001')
    .expect(200);

  assert.equal(response.headers['access-control-allow-origin'], '*');

  const preflight = await request(app)
    .options('/api/sync')
    .set('Origin', 'http://localhost:3001')
    .set('Access-Control-Request-Method', 'POST')
    .set('Access-Control-Request-Headers', 'content-type')
    .expect(204);

  assert.equal(preflight.headers['access-control-allow-origin'], '*');
  assert.match(preflight.headers['access-control-allow-methods'], /POST/);
});

/* --------------------------------------------- dashboard status write (PATCH) */

test('API-25 PATCH /api/messages/:id resolves an open report', async () => {
  await request(app).post('/api/messages').send(first).expect(200);

  const response = await request(app)
    .patch(`/api/messages/${first.id}`)
    .send({ status: 'RESOLVED' })
    .expect(200);

  assert.equal(response.body.success, true);
  assert.equal(response.body.message.status, 'RESOLVED');

  const rows = await pool.query('SELECT status FROM messages WHERE id = $1', [first.id]);
  assert.equal(rows.rows[0].status, 'RESOLVED');
});

test('API-25b PATCH changes nothing except status', async () => {
  await request(app).post('/api/messages').send(first).expect(200);

  const response = await request(app)
    .patch(`/api/messages/${first.id}`)
    .send({ status: 'RESOLVED', description: 'dashboard overwrite', urgency: 1 })
    .expect(200);

  assert.deepEqual(response.body.message, { ...first, status: 'RESOLVED' });
});

test('API-25c PATCH rejects an operator status the store does not carry', async () => {
  await request(app).post('/api/messages').send(first).expect(200);

  for (const body of [{ status: 'DISPATCHED' }, { status: 'RESCUED' }, { status: 'open' }, {}]) {
    const response = await request(app)
      .patch(`/api/messages/${first.id}`)
      .send(body)
      .expect(400);
    assert.equal(response.body.success, false);
  }

  const rows = await pool.query('SELECT status FROM messages WHERE id = $1', [first.id]);
  assert.equal(rows.rows[0].status, first.status, 'a rejected PATCH leaves the row alone');
});

test('API-25d PATCH on an unknown id returns 404 and invents no row', async () => {
  const response = await request(app)
    .patch('/api/messages/msg_missing')
    .send({ status: 'RESOLVED' })
    .expect(404);

  assert.equal(response.body.success, false);
  const rows = await pool.query('SELECT count(*)::int AS n FROM messages');
  assert.equal(rows.rows[0].n, 0, 'a dashboard write never creates a report');
});
