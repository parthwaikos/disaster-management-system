'use strict';

/**
 * Bulk synchronization integration tests (POST /api/sync) against real PostgreSQL.
 *
 * This endpoint is the one Person 1's Retrofit CloudSync.java calls, so the
 * request/response shapes here mirror the Gson payload exactly.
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

const countRows = async () => (await pool.query('SELECT count(*)::int AS n FROM messages')).rows[0].n;

/* ------------------------------------------------------- response contract */

test('API-15 an empty batch succeeds with zero counts', async () => {
  const response = await request(app).post('/api/sync').send({ messages: [] }).expect(200);
  assert.deepEqual(response.body, { success: true, count: 0, upserted: 0 });
  assert.equal(await countRows(), 0);
});

test('API-16 a multi-message batch inserts every report', async () => {
  const response = await request(app).post('/api/sync').send({ messages: fixtures }).expect(200);

  assert.deepEqual(response.body, { success: true, count: 3, upserted: 3 });
  assert.equal(await countRows(), 3);

  const stored = await pool.query('SELECT * FROM messages ORDER BY id');
  assert.deepEqual(
    stored.rows.map((row) => row.origin_device_id),
    ['device_A', 'device_B', 'device_C']
  );
  assert.deepEqual(
    stored.rows.map((row) => row.timestamp),
    ['1790000000000', '1790000001000', '1790000002000']
  );
});

test('API-16b Person 1 Retrofit payload shape is accepted unchanged', async () => {
  // Exactly what Gson serialises for SyncRequest { List<Message> messages }.
  const retrofitBody = JSON.parse(JSON.stringify({ messages: [first] }));
  const response = await request(app)
    .post('/api/sync')
    .set('Content-Type', 'application/json')
    .set('Accept', 'application/json')
    .send(retrofitBody)
    .expect(200);

  assert.equal(response.body.success, true);
  assert.equal(response.body.count, 1);
  assert.equal(typeof response.body.upserted, 'number');

  const stored = await pool.query('SELECT * FROM messages WHERE id = $1', [first.id]);
  assert.equal(stored.rowCount, 1);
  assert.equal(stored.rows[0].latitude, first.latitude);
  assert.equal(stored.rows[0].longitude, first.longitude);
});

/* ----------------------------------------------------------- merge in bulk */

test('API-17 duplicate ids inside one batch produce one row', async () => {
  const older = { ...first, timestamp: 1000, description: 'old' };
  const newer = { ...first, timestamp: 2000, description: 'new' };

  const response = await request(app).post('/api/sync').send({ messages: [older, newer] }).expect(200);
  assert.equal(response.body.count, 2);
  assert.equal(await countRows(), 1);

  const { rows } = await pool.query('SELECT * FROM messages WHERE id = $1', [first.id]);
  assert.equal(rows[0].timestamp, '2000');
  assert.equal(rows[0].description, 'new');
});

test('API-18 an older batch member cannot overwrite a newer stored report', async () => {
  const newer = { ...first, timestamp: 1790000005000, status: 'RESOLVED' };
  await request(app).post('/api/sync').send({ messages: [newer] }).expect(200);

  const response = await request(app)
    .post('/api/sync')
    .send({ messages: [{ ...first, timestamp: 1790000001000, status: 'OPEN' }] })
    .expect(200);

  assert.equal(response.body.count, 1);
  assert.equal(response.body.upserted, 0, 'a losing record is received but not written');

  const { rows } = await pool.query('SELECT * FROM messages WHERE id = $1', [first.id]);
  assert.equal(rows[0].status, 'RESOLVED');
  assert.equal(rows[0].timestamp, '1790000005000');
});

test('API-19 a newer batch member updates the stored report', async () => {
  await request(app).post('/api/sync').send({ messages: [first] }).expect(200);

  const newer = { ...first, timestamp: first.timestamp + 5000, status: 'RESOLVED', description: 'resolved' };
  const response = await request(app).post('/api/sync').send({ messages: [newer] }).expect(200);
  assert.equal(response.body.upserted, 1);

  const { rows } = await pool.query('SELECT * FROM messages WHERE id = $1', [first.id]);
  assert.equal(rows[0].status, 'RESOLVED');
  assert.equal(rows[0].description, 'resolved');
});

test('API-20 equal timestamps pick the agreed winner regardless of order', async () => {
  const openLow = { ...first, timestamp: 1790000009000, status: 'OPEN', description: 'aaa' };
  const resolvedHigh = { ...first, timestamp: 1790000009000, status: 'RESOLVED', description: 'zzz' };

  await request(app).post('/api/sync').send({ messages: [openLow, resolvedHigh] }).expect(200);
  let { rows } = await pool.query('SELECT * FROM messages WHERE id = $1', [first.id]);
  assert.equal(rows[0].status, 'RESOLVED');

  // Reverse order in a second batch must produce the same row.
  await request(app).post('/api/sync').send({ messages: [resolvedHigh, openLow] }).expect(200);
  ({ rows } = await pool.query('SELECT * FROM messages WHERE id = $1', [first.id]));
  assert.equal(rows[0].status, 'RESOLVED');
  assert.equal(rows[0].timestamp, '1790000009000');
});

/* -------------------------------------------------------------- atomicity */

test('API-21 one invalid batch member rolls back the whole batch', async () => {
  const response = await request(app)
    .post('/api/sync')
    .send({ messages: [first, second, { ...third, urgency: 99 }] })
    .expect(400);

  assert.equal(response.body.success, false);
  assert.match(response.body.error, /invalid/i);
  assert.ok(
    response.body.details.some((detail) => /messages\[2\]/.test(detail)),
    `expected per-message detail, got ${JSON.stringify(response.body.details)}`
  );
  assert.equal(await countRows(), 0, 'no message from a failed batch may be committed');
});

test('API-21b a batch that fails mid-way leaves earlier rows untouched', async () => {
  await request(app).post('/api/sync').send({ messages: [first] }).expect(200);

  await request(app)
    .post('/api/sync')
    .send({ messages: [{ ...second, id: 'new_row' }, { ...third, status: 'BROKEN' }] })
    .expect(400);

  const { rows } = await pool.query('SELECT id FROM messages');
  assert.deepEqual(rows.map((row) => row.id), [first.id]);
});

/* ------------------------------------------------------------ idempotency */

test('API-22 repeated synchronization is idempotent', async () => {
  const firstRun = await request(app).post('/api/sync').send({ messages: fixtures }).expect(200);
  assert.equal(firstRun.body.upserted, 3);

  const secondRun = await request(app).post('/api/sync').send({ messages: fixtures }).expect(200);
  assert.deepEqual(secondRun.body, { success: true, count: 3, upserted: 0 });
  assert.equal(await countRows(), 3);

  const thirdRun = await request(app).post('/api/sync').send({ messages: fixtures }).expect(200);
  assert.equal(thirdRun.body.upserted, 0);
  assert.equal(await countRows(), 3);
});

test('API-22b mixed batch counts only the rows that actually changed', async () => {
  await request(app).post('/api/sync').send({ messages: [first, second] }).expect(200);

  const response = await request(app)
    .post('/api/sync')
    .send({
      messages: [
        first, // unchanged
        { ...second, timestamp: second.timestamp + 1 }, // changed
        third, // new
      ],
    })
    .expect(200);

  assert.deepEqual(response.body, { success: true, count: 3, upserted: 2 });
});

/* ------------------------------------------------------------ concurrency */

test('API-23 concurrent uploads of the same id keep the newest report', async () => {
  const base = 1790000100000;
  const uploads = Array.from({ length: 12 }, (_, index) => {
    const timestamp = base + index * 1000;
    return request(app)
      .post('/api/sync')
      .send({ messages: [{ ...first, timestamp, description: `copy-${index}`, status: index % 2 ? 'RESOLVED' : 'OPEN' }] });
  });

  const responses = await Promise.all(uploads);
  for (const response of responses) {
    assert.equal(response.status, 200, `concurrent upload failed: ${JSON.stringify(response.body)}`);
  }

  const { rows } = await pool.query('SELECT * FROM messages WHERE id = $1', [first.id]);
  assert.equal(rows.length, 1, 'concurrency must not create duplicate rows');
  assert.equal(rows[0].timestamp, String(base + 11 * 1000), 'the newest upload must win');
  assert.equal(rows[0].description, 'copy-11');
});

test('API-23b concurrent batches with disjoint ids all commit', async () => {
  const batches = Array.from({ length: 6 }, (_, batchIndex) => {
    const messages = Array.from({ length: 5 }, (_, index) => ({
      ...first,
      id: `batch_${batchIndex}_${index}`,
      timestamp: first.timestamp + index,
    }));
    return request(app).post('/api/sync').send({ messages });
  });

  const responses = await Promise.all(batches);
  for (const response of responses) assert.equal(response.status, 200);
  assert.equal(await countRows(), 30);
});

test('API-23c concurrent conflicting batches with reversed id order do not deadlock', async () => {
  const ids = ['aa', 'bb', 'cc', 'dd', 'ee'];
  const makeBatch = (order, timestampOffset) =>
    request(app)
      .post('/api/sync')
      .send({
        messages: order.map((id) => ({ ...first, id, timestamp: first.timestamp + timestampOffset })),
      });

  const [forward, backward] = await Promise.all([
    makeBatch(ids, 1000),
    makeBatch([...ids].reverse(), 2000),
  ]);

  assert.equal(forward.status, 200, JSON.stringify(forward.body));
  assert.equal(backward.status, 200, JSON.stringify(backward.body));

  const { rows } = await pool.query('SELECT timestamp FROM messages ORDER BY id');
  assert.deepEqual(
    rows.map((row) => row.timestamp),
    ids.map(() => String(first.timestamp + 2000))
  );
});

/* ------------------------------------------------------- persistence shape */

test('all message fields survive the database round trip', async () => {
  await request(app).post('/api/sync').send({ messages: [third] }).expect(200);

  const response = await request(app).get('/api/messages').expect(200);
  assert.deepEqual(response.body, [third]);
});

test('unknown endpoints under /api still return a JSON 404', async () => {
  const response = await request(app).post('/api/sync/extra').expect(404);
  assert.equal(response.body.success, false);
});
