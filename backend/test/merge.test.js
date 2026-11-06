'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');

const { shouldReplace, mergeMessage, mergeAll, compareMessages } = require('../src/merge');
const matrix = require('./fixtures/merge-cases.json');

const base = Object.freeze({
  id: 'id1',
  type: 'NEED',
  urgency: 5,
  description: 'test',
  latitude: 18.5,
  longitude: 73.8,
  timestamp: 1000,
  originDeviceId: 'dev1',
  status: 'OPEN',
});

const make = (overrides = {}) => ({ ...base, ...overrides });

/** Deterministic nested-loop permutations, small n only. */
function permutations(items) {
  if (items.length <= 1) return [items];
  const out = [];
  items.forEach((item, index) => {
    const rest = [...items.slice(0, index), ...items.slice(index + 1)];
    for (const tail of permutations(rest)) out.push([item, ...tail]);
  });
  return out;
}

for (const testCase of matrix.cases) {
  test(`merge matrix: ${testCase.name}`, () => {
    const { existing, incoming, expectedWinner } = testCase;
    const winner = mergeMessage(existing, incoming);

    if (expectedWinner === 'incoming') {
      assert.deepEqual(winner, incoming, 'incoming record must win');
      assert.equal(shouldReplace(existing, incoming), true);
    } else if (expectedWinner === 'existing') {
      assert.deepEqual(winner, existing, 'stored record must win');
      assert.equal(shouldReplace(existing, incoming), false);
      
    } else {
      assert.deepEqual(winner, existing, 'identical records: stored record is kept');
      assert.equal(shouldReplace(existing, incoming), false, 'identical records must not cause a write');
    }
  });

  if (testCase.existing !== null) {
    test(`commutative: ${testCase.name}`, () => {
      const forward = mergeMessage(testCase.existing, testCase.incoming);
      const backward = mergeMessage(testCase.incoming, testCase.existing);
      assert.deepEqual(forward, backward, 'both arrival orders must agree');
      // `===` rather than assert.equal: 0 === -0, and strict deepEqual treats them as different.
      assert.ok(
        compareMessages(testCase.incoming, testCase.existing) ===
          -compareMessages(testCase.existing, testCase.incoming),
        'comparator must be antisymmetric'
      );
    });
  }
}

test('shouldReplace: no stored record always inserts', () => {
  assert.equal(shouldReplace(null, make()), true);
  assert.equal(shouldReplace(undefined, make()), true);
});

test('shouldReplace: identical record is not rewritten', () => {
  assert.equal(shouldReplace(make(), make()), false);
});

test('idempotent: merging the same winner twice changes nothing', () => {
  for (const testCase of matrix.cases) {
    if (testCase.existing === null) continue;
    const once = mergeMessage(testCase.existing, testCase.incoming);
    const twice = mergeMessage(once, testCase.incoming);
    assert.deepEqual(twice, once, `idempotence failed for ${testCase.name}`);
  }
});

test('associative: three conflicting copies of one id converge', () => {
  const older = make({ timestamp: 1000, description: 'old', status: 'OPEN' });
  const middle = make({ timestamp: 2000, description: 'mid', status: 'OPEN', urgency: 3 });
  const newest = make({ timestamp: 3000, description: 'new', status: 'RESOLVED', urgency: 1 });

  const left = mergeMessage(mergeMessage(older, middle), newest);
  const right = mergeMessage(older, mergeMessage(middle, newest));
  assert.deepEqual(left, right);
  assert.equal(left.timestamp, 3000);
  assert.equal(left.status, 'RESOLVED');
});

test('mergeAll: every arrival order yields the same row', () => {
  const copies = [
    make({ timestamp: 1000, description: 'b' }),
    make({ timestamp: 3000, description: 'a', status: 'OPEN' }),
    make({ timestamp: 3000, description: 'a', status: 'RESOLVED' }),
    make({ timestamp: 3000, description: 'c', status: 'RESOLVED' }),
  ];

  const results = permutations(copies).map((order) => mergeAll(order));
  for (const result of results.slice(1)) {
    assert.deepEqual(result[0], results[0][0], 'order must not change the merged row');
  }
  assert.equal(results[0].length, 1, 'one row per id');
  assert.equal(results[0][0].status, 'RESOLVED', 'RESOLVED wins the equal-timestamp tie');
  assert.equal(results[0][0].description, 'c', 'then the greater description wins');
});

test('mergeAll: distinct ids are all preserved', () => {
  const merged = mergeAll([make({ id: 'a' }), make({ id: 'b', timestamp: 2000 }), make({ id: 'a', timestamp: 500 })]);
  assert.deepEqual(merged.map((m) => m.id).sort(), ['a', 'b']);
  assert.equal(merged.find((m) => m.id === 'a').timestamp, 1000);
});

test('mergeAll: empty list is valid', () => {
  assert.deepEqual(mergeAll([]), []);
});

test('comparator ranks status above description at equal timestamps', () => {
  const resolvedLow = make({ timestamp: 5000, status: 'RESOLVED', description: 'aaa' });
  const openHigh = make({ timestamp: 5000, status: 'OPEN', description: 'zzz' });
  assert.deepEqual(mergeMessage(resolvedLow, openHigh), resolvedLow);
  assert.deepEqual(mergeMessage(openHigh, resolvedLow), resolvedLow);
});

test('timestamp comparison uses numbers, not string ordering', () => {
  const nine = make({ timestamp: 9 });
  const ten = make({ timestamp: 10 });
  assert.deepEqual(mergeMessage(nine, ten), ten, '10 is newer than 9');
});
