const express = require('express');
const cors = require('cors');
const initSqlJs = require('sql.js');
const fs = require('fs');
const path = require('path');

// ---------------------------------------------------------------------------
// App & Middleware
// ---------------------------------------------------------------------------
const app = express();
const PORT = process.env.PORT || 3000;
const DB_PATH = path.join(__dirname, 'mesh_network.db');

app.use(cors());
app.use(express.json({ limit: '10mb' }));

// Request logging middleware
app.use((req, res, next) => {
  const start = Date.now();
  res.on('finish', () => {
    const duration = Date.now() - start;
    console.log(
      `[${new Date().toISOString()}] ${req.method} ${req.originalUrl} → ${res.statusCode} (${duration}ms)`
    );
  });
  next();
});

// Serve static dashboard files
app.use(express.static(path.join(__dirname, 'public')));

// ---------------------------------------------------------------------------
// Database Setup  (sql.js — pure JS SQLite, no native compilation needed)
// ---------------------------------------------------------------------------
let db; // Will be initialized before server starts

function saveDb() {
  const data = db.export();
  const buffer = Buffer.from(data);
  fs.writeFileSync(DB_PATH, buffer);
}

// Auto-save every 30 seconds
let saveInterval;

async function initDb() {
  const SQL = await initSqlJs();

  // Load existing database or create a new one
  if (fs.existsSync(DB_PATH)) {
    const fileBuffer = fs.readFileSync(DB_PATH);
    db = new SQL.Database(fileBuffer);
    console.log('📂 Loaded existing database from disk.');
  } else {
    db = new SQL.Database();
    console.log('🆕 Created new database.');
  }

  db.run('PRAGMA journal_mode = WAL');
  db.run('PRAGMA foreign_keys = ON');

  db.run(`
    CREATE TABLE IF NOT EXISTS messages (
      id             TEXT PRIMARY KEY,
      type           TEXT NOT NULL CHECK(type IN ('NEED', 'RESOURCE')),
      urgency        INTEGER NOT NULL CHECK(urgency BETWEEN 1 AND 5),
      description    TEXT NOT NULL,
      latitude       REAL NOT NULL,
      longitude      REAL NOT NULL,
      timestamp      INTEGER NOT NULL,
      originDeviceId TEXT NOT NULL,
      status         TEXT NOT NULL DEFAULT 'OPEN' CHECK(status IN ('OPEN', 'RESOLVED')),
      createdAt      TEXT NOT NULL DEFAULT (datetime('now'))
    );
  `);

  saveDb();

  // Periodic save
  saveInterval = setInterval(saveDb, 30000);
}

// Helper: run a SELECT and return array of row-objects
function queryAll(sql, params) {
  const stmt = db.prepare(sql);
  if (params) stmt.bind(params);
  const rows = [];
  while (stmt.step()) {
    rows.push(stmt.getAsObject());
  }
  stmt.free();
  return rows;
}

// Helper: run a SELECT and return first row-object or null
function queryOne(sql, params) {
  const rows = queryAll(sql, params);
  return rows.length > 0 ? rows[0] : null;
}

// ---------------------------------------------------------------------------
// Routes
// ---------------------------------------------------------------------------

// POST /api/sync — Main sync endpoint used by the Android app
app.post('/api/sync', (req, res) => {
  try {
    const { messages } = req.body;

    if (!Array.isArray(messages)) {
      return res.status(400).json({ error: 'Request body must contain a "messages" array.' });
    }

    // Validate each message
    for (const msg of messages) {
      if (!msg.id || !msg.type || !msg.urgency || !msg.description ||
          msg.latitude == null || msg.longitude == null || !msg.timestamp || !msg.originDeviceId) {
        return res.status(400).json({
          error: 'Each message must have id, type, urgency, description, latitude, longitude, timestamp, and originDeviceId.',
          invalidMessage: msg
        });
      }
      if (!['NEED', 'RESOURCE'].includes(msg.type)) {
        return res.status(400).json({ error: `Invalid type "${msg.type}". Must be NEED or RESOURCE.` });
      }
      if (msg.urgency < 1 || msg.urgency > 5) {
        return res.status(400).json({ error: `Invalid urgency ${msg.urgency}. Must be 1–5.` });
      }
      // Default status to OPEN if missing
      if (!msg.status) msg.status = 'OPEN';
    }

    // LWW merge in a transaction
    let syncedCount = 0;
    db.run('BEGIN TRANSACTION');
    try {
      for (const msg of messages) {
        const existing = queryOne('SELECT * FROM messages WHERE id = ?', [msg.id]);
        if (!existing) {
          db.run(
            `INSERT INTO messages (id, type, urgency, description, latitude, longitude, timestamp, originDeviceId, status, createdAt)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, datetime('now'))`,
            [msg.id, msg.type, msg.urgency, msg.description, msg.latitude, msg.longitude, msg.timestamp, msg.originDeviceId, msg.status]
          );
          syncedCount++;
        } else if (msg.timestamp > existing.timestamp) {
          db.run(
            `UPDATE messages
                SET type = ?, urgency = ?, description = ?, latitude = ?, longitude = ?,
                    timestamp = ?, originDeviceId = ?, status = ?
              WHERE id = ?`,
            [msg.type, msg.urgency, msg.description, msg.latitude, msg.longitude, msg.timestamp, msg.originDeviceId, msg.status, msg.id]
          );
          syncedCount++;
        }
        // else: local copy is newer or equal — skip
      }
      db.run('COMMIT');
    } catch (txErr) {
      db.run('ROLLBACK');
      throw txErr;
    }

    saveDb();

    const allMessages = queryAll('SELECT * FROM messages ORDER BY timestamp DESC');

    return res.json({
      status: 'ok',
      syncedCount,
      messages: allMessages
    });
  } catch (err) {
    console.error('Sync error:', err);
    return res.status(500).json({ error: 'Internal server error during sync.' });
  }
});

// GET /api/messages — Return all messages (for the dashboard)
app.get('/api/messages', (_req, res) => {
  try {
    const messages = queryAll('SELECT * FROM messages ORDER BY timestamp DESC');
    return res.json({ messages, count: messages.length });
  } catch (err) {
    console.error('Error fetching messages:', err);
    return res.status(500).json({ error: 'Internal server error.' });
  }
});

// GET /api/messages/:id — Return a single message
app.get('/api/messages/:id', (req, res) => {
  try {
    const message = queryOne('SELECT * FROM messages WHERE id = ?', [req.params.id]);
    if (!message) {
      return res.status(404).json({ error: 'Message not found.' });
    }
    return res.json(message);
  } catch (err) {
    console.error('Error fetching message:', err);
    return res.status(500).json({ error: 'Internal server error.' });
  }
});

// DELETE /api/messages/:id — Delete a message
app.delete('/api/messages/:id', (req, res) => {
  try {
    const existing = queryOne('SELECT id FROM messages WHERE id = ?', [req.params.id]);
    if (!existing) {
      return res.status(404).json({ error: 'Message not found.' });
    }
    db.run('DELETE FROM messages WHERE id = ?', [req.params.id]);
    saveDb();
    return res.json({ status: 'ok', deleted: req.params.id });
  } catch (err) {
    console.error('Error deleting message:', err);
    return res.status(500).json({ error: 'Internal server error.' });
  }
});

// GET /api/stats — Dashboard statistics
app.get('/api/stats', (_req, res) => {
  try {
    const total = queryOne('SELECT COUNT(*) AS count FROM messages').count;

    const byType = queryAll(
      'SELECT type, COUNT(*) AS count FROM messages GROUP BY type'
    );

    const byUrgency = queryAll(
      'SELECT urgency, COUNT(*) AS count FROM messages GROUP BY urgency ORDER BY urgency'
    );

    const byStatus = queryAll(
      'SELECT status, COUNT(*) AS count FROM messages GROUP BY status'
    );

    return res.json({ total, byType, byUrgency, byStatus });
  } catch (err) {
    console.error('Error fetching stats:', err);
    return res.status(500).json({ error: 'Internal server error.' });
  }
});

// ---------------------------------------------------------------------------
// Start
// ---------------------------------------------------------------------------
initDb().then(() => {
  app.listen(PORT, () => {
    console.log(`🚨 Disaster Mesh Network backend listening on http://localhost:${PORT}`);
    console.log(`📊 Dashboard available at http://localhost:${PORT}`);
  });
}).catch((err) => {
  console.error('Failed to initialize database:', err);
  process.exit(1);
});

// Graceful shutdown: save DB
process.on('SIGINT', () => {
  console.log('\n💾 Saving database before exit...');
  clearInterval(saveInterval);
  saveDb();
  process.exit(0);
});
process.on('SIGTERM', () => {
  clearInterval(saveInterval);
  saveDb();
  process.exit(0);
});
