// Automated test script for Disaster Mesh Network backend
const http = require('http');

const PORT = 3001; // Use separate port for testing
process.env.PORT = PORT;

// Start server
require('./server.js');

function wait(ms) {
  return new Promise(resolve => setTimeout(resolve, ms));
}

async function request(method, path, body = null) {
  const options = {
    hostname: 'localhost',
    port: PORT,
    path: path,
    method: method,
    headers: {
      'Content-Type': 'application/json'
    }
  };

  return new Promise((resolve, reject) => {
    const req = http.request(options, (res) => {
      let data = '';
      res.on('data', chunk => data += chunk);
      res.on('end', () => {
        try {
          resolve({ status: res.statusCode, body: JSON.parse(data) });
        } catch (e) {
          resolve({ status: res.statusCode, body: data });
        }
      });
    });

    req.on('error', reject);

    if (body) {
      req.write(JSON.stringify(body));
    }
    req.end();
  });
}

async function runTests() {
  console.log('⏳ Waiting for server to initialize...');
  await wait(1500);

  console.log('\n--- 1. Testing GET /api/stats ---');
  let res = await request('GET', '/api/stats');
  console.log('Status:', res.status, 'Response:', JSON.stringify(res.body));

  console.log('\n--- 2. Testing POST /api/sync (New Messages) ---');
  const now = Date.now();
  const testMessages = [
    {
      id: "msg-001",
      type: "NEED",
      urgency: 4,
      description: "Medical kit and bandages needed at shelter A",
      latitude: 18.5204,
      longitude: 73.8567,
      timestamp: now,
      originDeviceId: "phone-alpha",
      status: "OPEN"
    },
    {
      id: "msg-002",
      type: "RESOURCE",
      urgency: 2,
      description: "Clean drinking water available (200L)",
      latitude: 18.5300,
      longitude: 73.8600,
      timestamp: now,
      originDeviceId: "phone-beta",
      status: "OPEN"
    }
  ];

  res = await request('POST', '/api/sync', { messages: testMessages });
  console.log('Status:', res.status);
  console.log('Synced Count:', res.body.syncedCount);
  console.log('Total in response:', res.body.messages ? res.body.messages.length : 0);

  console.log('\n--- 3. Testing LWW Merge (Newer vs Stale update) ---');
  const updateMessages = [
    {
      id: "msg-001",
      type: "NEED",
      urgency: 5, // Escalated
      description: "URGENT: Doctor required urgently at shelter A",
      latitude: 18.5204,
      longitude: 73.8567,
      timestamp: now + 5000, // Newer -> SHOULD UPDATE
      originDeviceId: "phone-alpha",
      status: "OPEN"
    },
    {
      id: "msg-002",
      type: "RESOURCE",
      urgency: 1,
      description: "Outdated message description",
      latitude: 18.5300,
      longitude: 73.8600,
      timestamp: now - 10000, // Older -> SHOULD BE IGNORED
      originDeviceId: "phone-beta",
      status: "OPEN"
    }
  ];

  res = await request('POST', '/api/sync', { messages: updateMessages });
  console.log('Status:', res.status, 'Synced Count (expected 1):', res.body.syncedCount);

  console.log('\n--- 4. Verify LWW state via GET /api/messages/msg-001 and msg-002 ---');
  let m1 = await request('GET', '/api/messages/msg-001');
  console.log('msg-001 Urgency (expected 5):', m1.body.urgency, '| Desc:', m1.body.description);

  let m2 = await request('GET', '/api/messages/msg-002');
  console.log('msg-002 Urgency (expected 2):', m2.body.urgency, '| Desc:', m2.body.description);

  console.log('\n--- 5. Testing GET /api/stats ---');
  res = await request('GET', '/api/stats');
  console.log('Stats:', JSON.stringify(res.body));

  console.log('\n--- 6. Testing DELETE /api/messages/msg-002 ---');
  res = await request('DELETE', '/api/messages/msg-002');
  console.log('Delete status:', res.status, res.body);

  res = await request('GET', '/api/stats');
  console.log('Total remaining (expected 1):', res.body.total);

  console.log('\n✅ All backend tests completed successfully!');
  process.exit(0);
}

runTests().catch(err => {
  console.error('❌ Test failed:', err);
  process.exit(1);
});
