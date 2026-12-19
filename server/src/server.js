import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { DatabaseSync } from 'node:sqlite';
import { WebSocketServer } from 'ws';
import { runBackup } from './backup.js';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const SERVER_ROOT = path.resolve(__dirname, '..');
const DATA_DIR = path.resolve(process.env.AGRI_DATA_DIR || process.env.DATA_DIR || path.join(SERVER_ROOT, 'data'));
const MEDIA_DIR = path.join(DATA_DIR, 'media');
const DB_PATH = path.join(DATA_DIR, 'agri.db');
const PORT = Number(process.env.PORT || 8787);
const HOST = process.env.HOST || '0.0.0.0';
const MAX_MEDIA_BYTES = Number(process.env.AGRI_MAX_MEDIA_BYTES || 300 * 1024 * 1024);
const CHUNK_LIMIT = 2 * 1024 * 1024;
const JSON_LIMIT = 1024 * 1024;
const MAX_ENVELOPE_B64 = 900 * 1024;

fs.mkdirSync(MEDIA_DIR, { recursive: true });
fs.mkdirSync(path.join(DATA_DIR, 'backups'), { recursive: true });

const db = new DatabaseSync(DB_PATH);
db.exec('PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000;');
db.exec(`
CREATE TABLE IF NOT EXISTS portals (
  id TEXT PRIMARY KEY,
  auth_hash TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS accounts (
  id TEXT PRIMARY KEY,
  portal_id TEXT NOT NULL REFERENCES portals(id),
  display_name TEXT NOT NULL,
  role TEXT NOT NULL DEFAULT 'member',
  avatar_b64 TEXT,
  created_at INTEGER NOT NULL,
  active INTEGER NOT NULL DEFAULT 1
);
CREATE INDEX IF NOT EXISTS idx_accounts_portal ON accounts(portal_id);
CREATE TABLE IF NOT EXISTS devices (
  id TEXT PRIMARY KEY,
  account_id TEXT NOT NULL REFERENCES accounts(id),
  portal_id TEXT NOT NULL REFERENCES portals(id),
  device_name TEXT NOT NULL,
  identity_key TEXT NOT NULL,
  registration_id INTEGER NOT NULL,
  signed_pre_key_id INTEGER NOT NULL,
  signed_pre_key_public TEXT NOT NULL,
  signed_pre_key_signature TEXT NOT NULL,
  kyber_pre_key_id INTEGER NOT NULL,
  kyber_pre_key_public TEXT NOT NULL,
  kyber_pre_key_signature TEXT NOT NULL,
  token_hash TEXT NOT NULL UNIQUE,
  created_at INTEGER NOT NULL,
  last_seen_at INTEGER,
  revoked_at INTEGER
);
CREATE INDEX IF NOT EXISTS idx_devices_account ON devices(account_id);
CREATE INDEX IF NOT EXISTS idx_devices_portal ON devices(portal_id);
CREATE TABLE IF NOT EXISTS envelopes (
  seq INTEGER PRIMARY KEY AUTOINCREMENT,
  id TEXT NOT NULL UNIQUE,
  portal_id TEXT NOT NULL,
  logical_id TEXT NOT NULL,
  sender_account_id TEXT NOT NULL,
  sender_device_id TEXT NOT NULL,
  recipient_account_id TEXT NOT NULL,
  recipient_device_id TEXT NOT NULL,
  cipher_type INTEGER NOT NULL,
  ciphertext TEXT NOT NULL,
  sent_at INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  delivered_at INTEGER,
  read_at INTEGER,
  UNIQUE(logical_id, sender_device_id, recipient_device_id)
);
CREATE INDEX IF NOT EXISTS idx_envelopes_recipient ON envelopes(recipient_device_id, seq);
CREATE INDEX IF NOT EXISTS idx_envelopes_logical ON envelopes(sender_account_id, logical_id);
CREATE TABLE IF NOT EXISTS media (
  id TEXT PRIMARY KEY,
  portal_id TEXT NOT NULL,
  owner_account_id TEXT NOT NULL,
  declared_size INTEGER NOT NULL,
  size INTEGER NOT NULL DEFAULT 0,
  sha256 TEXT,
  status TEXT NOT NULL DEFAULT 'uploading',
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS media_access (
  media_id TEXT NOT NULL REFERENCES media(id) ON DELETE CASCADE,
  account_id TEXT NOT NULL,
  PRIMARY KEY (media_id, account_id)
);
`);

const nowSec = () => Math.floor(Date.now() / 1000);
const nowMs = () => Date.now();
const sha256hex = (s) => crypto.createHash('sha256').update(s).digest('hex');
const randomToken = () => crypto.randomBytes(32).toString('hex');

let ADMIN_TOKEN = process.env.AGRI_ADMIN_TOKEN || process.env.ADMIN_TOKEN || '';
if (!ADMIN_TOKEN) {
  const adminFile = path.join(DATA_DIR, 'admin-token.txt');
  if (fs.existsSync(adminFile)) ADMIN_TOKEN = fs.readFileSync(adminFile, 'utf8').trim();
  else {
    ADMIN_TOKEN = randomToken();
    fs.writeFileSync(adminFile, `${ADMIN_TOKEN}\n`, { mode: 0o600 });
  }
}

function readBody(req, limit) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', (c) => {
      total += c.length;
      if (total > limit) {
        reject(Object.assign(new Error('Payload too large'), { status: 413 }));
        req.destroy();
        return;
      }
      chunks.push(c);
    });
    req.on('end', () => resolve(Buffer.concat(chunks)));
    req.on('error', reject);
  });
}

async function readJson(req, limit = JSON_LIMIT) {
  const buf = await readBody(req, limit);
  if (!buf.length) return {};
  try {
    const v = JSON.parse(buf.toString('utf8'));
    if (!v || typeof v !== 'object' || Array.isArray(v)) throw new Error('not object');
    return v;
  } catch {
    throw Object.assign(new Error('Invalid JSON body'), { status: 400 });
  }
}

function sendJson(res, status, obj) {
  const buf = Buffer.from(JSON.stringify(obj));
  res.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': buf.length,
    'cache-control': 'no-store',
    'x-content-type-options': 'nosniff',
  });
  res.end(buf);
}

class HttpError extends Error {
  constructor(status, message) { super(message); this.status = status; }
}
const bad = (status, msg) => { throw new HttpError(status, msg); };
const safeEqual = (a, b) => {
  const x = Buffer.from(String(a)), y = Buffer.from(String(b));
  return x.length === y.length && crypto.timingSafeEqual(x, y);
};

// ---- rate limiting (in-memory, per process) ----
const buckets = new Map();
function allow(key, limit, windowMs) {
  const now = Date.now();
  let b = buckets.get(key);
  if (!b || now - b.start > windowMs) { b = { start: now, count: 0 }; buckets.set(key, b); }
  b.count += 1;
  return b.count <= limit;
}
setInterval(() => {
  const now = Date.now();
  for (const [k, b] of buckets) if (now - b.start > 10 * 60_000) buckets.delete(k);
}, 60_000).unref();

function clientIp(req) {
  const fwd = req.headers['x-forwarded-for'];
  if (typeof fwd === 'string' && fwd.length) return fwd.split(',')[0].trim();
  return req.socket.remoteAddress || 'unknown';
}

// ---- validation helpers ----
function text(v, name, min, max) {
  if (typeof v !== 'string') bad(400, `${name} is required`);
  const s = v.trim();
  if (s.length < min || s.length > max) bad(400, `${name} must be ${min}-${max} characters`);
  for (const ch of s) {
    const c = ch.codePointAt(0);
    if (c < 32 && c !== 10) bad(400, `${name} contains a control character`);
  }
  return s;
}
function b64(v, name, minBytes, maxBytes) {
  if (typeof v !== 'string' || !v.length) bad(400, `${name} is required`);
  const buf = Buffer.from(v, 'base64');
  if (!buf.length || buf.length < minBytes || buf.length > maxBytes) bad(400, `${name} has an invalid size`);
  if (buf.toString('base64').replace(/=+$/, '') !== v.replace(/=+$/, '')) bad(400, `${name} is not valid base64`);
  return buf;
}
function hex(v, name, bytes) {
  if (typeof v !== 'string' || !new RegExp(`^[0-9a-f]{${bytes * 2}}$`).test(v)) bad(400, `${name} is invalid`);
  return v;
}
function int(v, name, min, max) {
  if (!Number.isInteger(v) || v < min || v > max) bad(400, `${name} is invalid`);
  return v;
}
function uuidLike(v, name) {
  if (typeof v !== 'string' || !/^[A-Za-z0-9_-]{8,80}$/.test(v)) bad(400, `${name} is invalid`);
  return v;
}

function publicAccount(accountId) {
  const a = db.prepare('SELECT id, display_name, role, avatar_b64 FROM accounts WHERE id = ? AND active = 1').get(accountId);
  if (!a) return null;
  return { id: a.id, displayName: a.display_name, role: a.role, avatarB64: a.avatar_b64 || null };
}
function deviceBundle(d) {
  return {
    deviceId: d.id,
    deviceName: d.device_name,
    registrationId: d.registration_id,
    identityKey: d.identity_key,
    signedPreKeyId: d.signed_pre_key_id,
    signedPreKeyPublic: d.signed_pre_key_public,
    signedPreKeySignature: d.signed_pre_key_signature,
    kyberPreKeyId: d.kyber_pre_key_id,
    kyberPreKeyPublic: d.kyber_pre_key_public,
    kyberPreKeySignature: d.kyber_pre_key_signature,
    preKeyId: -1,
    preKeyPublic: null,
  };
}
function devicesForAccount(accountId) {
  return db.prepare('SELECT * FROM devices WHERE account_id = ? AND revoked_at IS NULL ORDER BY created_at').all(accountId).map(deviceBundle);
}
function contactsPayload(auth) {
  const accounts = db.prepare('SELECT id, display_name, role, avatar_b64 FROM accounts WHERE active = 1 AND portal_id = ? AND id != ? ORDER BY created_at').all(auth.portalId, auth.accountId);
  const contacts = accounts.map((a) => ({
    id: a.id, displayName: a.display_name, role: a.role, avatarB64: a.avatar_b64 || null,
    devices: devicesForAccount(a.id),
  })).filter((c) => c.devices.length > 0);
  const ownDevices = db.prepare('SELECT * FROM devices WHERE account_id = ? AND revoked_at IS NULL ORDER BY created_at').all(auth.accountId)
    .map((d) => ({ ...deviceBundle(d), createdAt: d.created_at, lastSeenAt: d.last_seen_at, current: d.id === auth.deviceId }));
  return { self: publicAccount(auth.accountId), portalId: auth.portalId, contacts, ownDevices, serverTime: nowMs() };
}
function accountInPortal(accountId, portalId) {
  return db.prepare('SELECT id FROM accounts WHERE id = ? AND portal_id = ? AND active = 1').get(accountId, portalId);
}

function authenticate(req) {
  const h = req.headers.authorization || '';
  const token = h.startsWith('Bearer ') ? h.slice(7).trim() : '';
  if (!token) return null;
  return db.prepare(`
    SELECT d.*, a.display_name, a.role, a.active AS account_active
    FROM devices d JOIN accounts a ON a.id = d.account_id
    WHERE d.token_hash = ? AND d.revoked_at IS NULL AND a.active = 1 AND d.portal_id = a.portal_id
  `).get(sha256hex(token)) || null;
}
function requireAuth(req) {
  const device = authenticate(req);
  if (!device) bad(401, 'Unauthorized device');
  return { accountId: device.account_id, deviceId: device.id, portalId: device.portal_id, device };
}
function requireAdmin(req) {
  const t = req.headers['x-admin-token'];
  if (typeof t !== 'string' || !t.length) bad(401, 'Admin token required');
  if (!safeEqual(t, ADMIN_TOKEN)) bad(401, 'Invalid admin token');
}

// ---- websocket state ----
const connections = new Map(); // deviceId -> Set<ws>
const wsMeta = new Map(); // ws -> {deviceId, accountId, portalId, shareOnline, shareLastSeen}

function sendWs(ws, obj) {
  if (ws.readyState === 1) {
    try { ws.send(JSON.stringify(obj)); } catch { /* ignore */ }
  }
}
function sendToDevice(deviceId, obj) {
  const set = connections.get(deviceId);
  if (!set) return;
  for (const ws of set) sendWs(ws, obj);
}
function sendToAccount(accountId, obj) {
  const rows = db.prepare('SELECT id FROM devices WHERE account_id = ? AND revoked_at IS NULL').all(accountId);
  for (const r of rows) sendToDevice(r.id, obj);
}
function accountOnline(accountId) {
  for (const set of connections.values()) {
    for (const ws of set) {
      const m = wsMeta.get(ws);
      if (m && m.accountId === accountId && m.shareOnline) return true;
    }
  }
  return false;
}
function broadcastPresence(portalId, accountId, { online = null, lastSeen = null, force = false } = {}) {
  const isOnline = online === null ? accountOnline(accountId) : online;
  let sharing = force;
  for (const set of connections.values()) {
    for (const ws of set) {
      const m = wsMeta.get(ws);
      if (m && m.accountId === accountId && (m.shareOnline || m.shareLastSeen)) sharing = true;
    }
  }
  if (!sharing) return;
  const payload = { type: 'presence', accountId, online: isOnline, lastSeenAt: lastSeen };
  for (const set of connections.values()) {
    for (const ws of set) {
      const m = wsMeta.get(ws);
      if (m && m.portalId === portalId && m.accountId !== accountId) sendWs(ws, payload);
    }
  }
}
function broadcastContactsChanged(portalId) {
  let payload = null;
  for (const set of connections.values()) {
    for (const ws of set) {
      const m = wsMeta.get(ws);
      if (m && m.portalId === portalId) {
        payload = payload || { type: 'contacts_changed' };
        sendWs(ws, payload);
      }
    }
  }
}
function revokeDevice(device) {
  if (device.revoked_at) return;
  db.prepare('UPDATE devices SET revoked_at = ? WHERE id = ?').run(nowMs(), device.id);
  const set = connections.get(device.id);
  if (set) {
    for (const ws of [...set]) {
      sendWs(ws, { type: 'revoked' });
      try { ws.close(4003, 'Device revoked'); } catch { /* ignore */ }
    }
  }
  broadcastContactsChanged(device.portal_id);
}

const server = http.createServer(async (req, res) => {
  const ip = clientIp(req);
  const url = new URL(req.url, 'http://localhost');
  const p = url.pathname;
  const method = req.method || 'GET';
  const route = `${method} ${p}`;
  try {
    if (p.startsWith('/api/') && !allow(`api:${ip}`, 1800, 60_000)) bad(429, 'Too many requests');

    if (route === 'GET /health') return sendJson(res, 200, { ok: true, service: 'agri', time: nowMs(), version: '1.1.0', model: 'password-portals' });

    // ---------- Join a password portal (first device of an account) ----------
    if (route === 'POST /api/v1/portals/join') {
      if (!allow(`join:${ip}`, 12, 60_000)) bad(429, 'Too many attempts. Wait a minute and try again.');
      const body = await readJson(req);
      const portalId = hex(body.portalId, 'portalId', 32);
      const portalAuth = hex(body.portalAuth, 'portalAuth', 32);
      const displayName = text(body.displayName, 'Your name', 1, 40);
      const deviceName = text(body.deviceName || 'Android device', 'Device name', 1, 60);
      const identityKey = b64(body.identityKey, 'identityKey', 32, 64);
      const registrationId = int(body.registrationId, 'registrationId', 1, 0x3fff);
      const spk = body.signedPreKey || {};
      const spkId = int(spk.id, 'signedPreKey.id', 0, 0x7fffffff);
      const spkPub = b64(spk.publicKey, 'signedPreKey.publicKey', 32, 64);
      const spkSig = b64(spk.signature, 'signedPreKey.signature', 32, 128);
      const kyber = body.kyberPreKey || {};
      const kyberId = int(kyber.id, 'kyberPreKey.id', 0, 0x7fffffff);
      const kyberPub = b64(kyber.publicKey, 'kyberPreKey.publicKey', 512, 4096);
      const kyberSig = b64(kyber.signature, 'kyberPreKey.signature', 32, 128);
      let avatarB64 = null;
      if (body.avatarB64 != null) avatarB64 = b64(body.avatarB64, 'avatarB64', 16, 300 * 1024).toString('base64');

      const authHash = sha256hex(portalAuth);
      const token = randomToken();
      const deviceId = crypto.randomUUID();
      const accountId = crypto.randomUUID();
      const t = nowMs();
      db.exec('BEGIN IMMEDIATE');
      try {
        const portal = db.prepare('SELECT * FROM portals WHERE id = ?').get(portalId);
        if (portal) {
          if (!safeEqual(portal.auth_hash, authHash)) bad(403, 'Wrong portal password');
        } else {
          db.prepare('INSERT INTO portals(id, auth_hash, created_at) VALUES (?, ?, ?)').run(portalId, authHash, t);
        }
        db.prepare('INSERT INTO accounts(id, portal_id, display_name, role, avatar_b64, created_at, active) VALUES (?, ?, ?, ?, ?, ?, 1)')
          .run(accountId, portalId, displayName, 'member', avatarB64, t);
        db.prepare(`INSERT INTO devices(id, account_id, portal_id, device_name, identity_key, registration_id,
          signed_pre_key_id, signed_pre_key_public, signed_pre_key_signature,
          kyber_pre_key_id, kyber_pre_key_public, kyber_pre_key_signature,
          token_hash, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`)
          .run(deviceId, accountId, portalId, deviceName, identityKey.toString('base64'), registrationId,
            spkId, spkPub.toString('base64'), spkSig.toString('base64'),
            kyberId, kyberPub.toString('base64'), kyberSig.toString('base64'), sha256hex(token), t);
        db.exec('COMMIT');
      } catch (e) {
        db.exec('ROLLBACK');
        throw e;
      }
      const auth = { accountId, deviceId, portalId };
      const payload = contactsPayload(auth);
      broadcastContactsChanged(portalId);
      return sendJson(res, 201, { token, accountId, deviceId, portalId, ...payload });
    }

    // ---------- Admin ----------
    if (p === '/admin/accounts' && method === 'GET') {
      requireAdmin(req);
      const accounts = db.prepare('SELECT id, portal_id, display_name, role, avatar_b64, created_at, active FROM accounts ORDER BY created_at').all();
      return sendJson(res, 200, {
        accounts: accounts.map((a) => ({
          id: a.id, portalId: a.portal_id, displayName: a.display_name, role: a.role, active: !!a.active, createdAt: a.created_at,
          devices: db.prepare('SELECT id, device_name, created_at, last_seen_at, revoked_at FROM devices WHERE account_id = ? ORDER BY created_at').all(a.id)
            .map((d) => ({ id: d.id, deviceName: d.device_name, createdAt: d.created_at, lastSeenAt: d.last_seen_at, revoked: !!d.revoked_at })),
        })),
      });
    }
    let m;
    if ((m = p.match(/^\/admin\/devices\/([^/]+)\/revoke$/)) && method === 'POST') {
      requireAdmin(req);
      const device = db.prepare('SELECT * FROM devices WHERE id = ?').get(m[1]);
      if (!device) bad(404, 'Device not found');
      revokeDevice(device);
      return sendJson(res, 200, { ok: true });
    }
    if ((m = p.match(/^\/admin\/accounts\/([^/]+)\/avatar$/)) && method === 'POST') {
      requireAdmin(req);
      const body = await readJson(req);
      const av = body.avatarB64 == null ? null : b64(body.avatarB64, 'avatarB64', 16, 300 * 1024).toString('base64');
      const account = db.prepare('SELECT portal_id FROM accounts WHERE id = ? AND active = 1').get(m[1]);
      if (!account) bad(404, 'Account not found');
      db.prepare('UPDATE accounts SET avatar_b64 = ? WHERE id = ?').run(av, m[1]);
      broadcastContactsChanged(account.portal_id);
      return sendJson(res, 200, { ok: true });
    }

    // ---------- Authenticated API ----------
    const auth = requireAuth(req);
    if (!allow(`dev:${auth.deviceId}`, 2400, 60_000)) bad(429, 'Too many requests from this device');
    db.prepare('UPDATE devices SET last_seen_at = ? WHERE id = ?').run(nowSec(), auth.deviceId);

    if (route === 'POST /api/v1/auth/rotate') {
      const token = randomToken();
      db.prepare('UPDATE devices SET token_hash = ? WHERE id = ?').run(sha256hex(token), auth.deviceId);
      return sendJson(res, 200, { token, rotatedAt: nowMs() });
    }
    if (route === 'GET /api/v1/me' || route === 'GET /api/v1/contacts') {
      return sendJson(res, 200, contactsPayload(auth));
    }
    if (route === 'PUT /api/v1/me/profile') {
      const body = await readJson(req);
      let displayName = null;
      if (body.displayName != null) displayName = text(body.displayName, 'Your name', 1, 40);
      let avatarB64 = null;
      if (body.avatarB64 != null) avatarB64 = b64(body.avatarB64, 'avatarB64', 16, 300 * 1024).toString('base64');
      if (displayName === null && avatarB64 === null) bad(400, 'Nothing to update');
      db.prepare('UPDATE accounts SET display_name = COALESCE(?, display_name), avatar_b64 = COALESCE(?, avatar_b64) WHERE id = ?')
        .run(displayName, avatarB64, auth.accountId);
      broadcastContactsChanged(auth.portalId);
      return sendJson(res, 200, { ok: true, self: publicAccount(auth.accountId) });
    }
    if (route === 'GET /api/v1/devices') {
      const rows = db.prepare('SELECT id, device_name, created_at, last_seen_at FROM devices WHERE account_id = ? AND revoked_at IS NULL ORDER BY created_at').all(auth.accountId);
      return sendJson(res, 200, { devices: rows.map((d) => ({ deviceId: d.id, deviceName: d.device_name, createdAt: d.created_at, lastSeenAt: d.last_seen_at, current: d.id === auth.deviceId })) });
    }
    if ((m = p.match(/^\/api\/v1\/devices\/([^/]+)$/)) && method === 'DELETE') {
      const d = db.prepare('SELECT * FROM devices WHERE id = ?').get(m[1]);
      if (!d || d.account_id !== auth.accountId) bad(404, 'Device not found');
      if (d.id === auth.deviceId) bad(409, 'You cannot revoke the device you are using. Ask the administrator to revoke it.');
      revokeDevice(d);
      return sendJson(res, 200, { ok: true });
    }

    // ---------- Message relay ----------
    if (route === 'POST /api/v1/messages') {
      const body = await readJson(req);
      const logicalId = uuidLike(body.logicalId, 'logicalId');
      if (!Array.isArray(body.envelopes) || body.envelopes.length < 1 || body.envelopes.length > 64) bad(400, 'envelopes is invalid');
      const t = nowMs();
      const existing = db.prepare('SELECT * FROM envelopes WHERE logical_id = ? AND sender_device_id = ?').all(logicalId, auth.deviceId);
      if (existing.length) {
        return sendJson(res, 200, { logicalId, duplicate: true, envelopes: existing.map((e) => ({ id: e.id, recipientAccountId: e.recipient_account_id, recipientDeviceId: e.recipient_device_id })) });
      }
      const prepared = [];
      const seenDevices = new Set();
      let hasPrimary = false;
      for (const env of body.envelopes) {
        const rid = uuidLike(env.recipientAccountId, 'recipientAccountId');
        const did = uuidLike(env.recipientDeviceId, 'recipientDeviceId');
        if (seenDevices.has(did)) bad(400, 'Duplicate recipient device');
        seenDevices.add(did);
        const dev = db.prepare('SELECT * FROM devices WHERE id = ? AND revoked_at IS NULL').get(did);
        if (!dev || dev.account_id !== rid || dev.portal_id !== auth.portalId) bad(403, 'Recipient device is not active in this portal');
        if (rid !== auth.accountId) {
          if (!accountInPortal(rid, auth.portalId)) bad(403, 'Recipient is not active in this portal');
          hasPrimary = true;
        } else if (dev.account_id !== auth.accountId) {
          bad(403, 'Recipient mismatch');
        }
        const type = int(env.cipherType, 'cipherType', 1, 10);
        if (typeof env.ciphertext !== 'string' || env.ciphertext.length < 8 || env.ciphertext.length > MAX_ENVELOPE_B64) bad(400, 'ciphertext is invalid');
        Buffer.from(env.ciphertext, 'base64');
        prepared.push({ id: crypto.randomUUID(), rid, did, type, ciphertext: env.ciphertext });
      }
      if (!hasPrimary) bad(400, 'Message has no recipient envelope');
      const sentAt = Number.isFinite(body.sentAt) ? Math.trunc(body.sentAt) : t;
      const inserted = [];
      db.exec('BEGIN IMMEDIATE');
      try {
        const ins = db.prepare(`INSERT OR IGNORE INTO envelopes(id, portal_id, logical_id, sender_account_id, sender_device_id, recipient_account_id, recipient_device_id, cipher_type, ciphertext, sent_at, created_at)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`);
        for (const e of prepared) {
          const r = ins.run(e.id, auth.portalId, logicalId, auth.accountId, auth.deviceId, e.rid, e.did, e.type, e.ciphertext, sentAt, t);
          if (r.changes) inserted.push(e);
        }
        db.exec('COMMIT');
      } catch (e) {
        db.exec('ROLLBACK');
        throw e;
      }
      for (const e of inserted) {
        const row = db.prepare('SELECT * FROM envelopes WHERE id = ?').get(e.id);
        sendToDevice(e.did, { type: 'message', envelope: envelopeJson(row) });
      }
      return sendJson(res, 201, { logicalId, envelopes: inserted.map((e) => ({ id: e.id, recipientAccountId: e.rid, recipientDeviceId: e.did })) });
    }
    if (route === 'GET /api/v1/messages') {
      const after = Math.max(0, Number.parseInt(url.searchParams.get('after') || '0', 10) || 0);
      const limit = Math.min(500, Math.max(1, Number.parseInt(url.searchParams.get('limit') || '200', 10) || 200));
      const rows = db.prepare('SELECT * FROM envelopes WHERE recipient_device_id = ? AND seq > ? ORDER BY seq ASC LIMIT ?').all(auth.deviceId, after, limit);
      const nextCursor = rows.length ? rows[rows.length - 1].seq : after;
      // Physical delivery only: the client still has to decrypt and acknowledge.
      const mark = db.prepare('UPDATE envelopes SET delivered_at = COALESCE(delivered_at, ?) WHERE id = ?');
      const now = nowMs();
      for (const row of rows) mark.run(now, row.id);
      return sendJson(res, 200, { messages: rows.map(envelopeJson), nextCursor, hasMore: rows.length === limit });
    }
    if ((m = p.match(/^\/api\/v1\/messages\/([^/]+)\/(delivered|read)$/)) && method === 'POST') {
      const env = db.prepare('SELECT * FROM envelopes WHERE id = ?').get(m[1]);
      if (!env || env.recipient_account_id !== auth.accountId || env.portal_id !== auth.portalId) bad(404, 'Message not found');
      const t = nowMs();
      if (m[2] === 'read') {
        db.prepare('UPDATE envelopes SET delivered_at = COALESCE(delivered_at, ?), read_at = COALESCE(read_at, ?) WHERE id = ?').run(t, t, env.id);
      } else {
        db.prepare('UPDATE envelopes SET delivered_at = COALESCE(delivered_at, ?) WHERE id = ?').run(t, env.id);
      }
      if (env.sender_account_id !== env.recipient_account_id) {
        sendToAccount(env.sender_account_id, {
          type: 'receipt', logicalId: env.logical_id, recipientAccountId: env.recipient_account_id, status: m[2], at: t,
        });
      }
      return sendJson(res, 200, { ok: true });
    }

    // ---------- Encrypted media ----------
    if (route === 'POST /api/v1/media/init') {
      const body = await readJson(req);
      const id = uuidLike(body.id, 'id');
      const declaredSize = int(body.declaredSize, 'declaredSize', 1, MAX_MEDIA_BYTES);
      if (!Array.isArray(body.accessAccountIds) || body.accessAccountIds.length > 64) bad(400, 'accessAccountIds is invalid');
      const access = new Set([auth.accountId]);
      for (const a of body.accessAccountIds) {
        const rid = uuidLike(a, 'accessAccountId');
        if (!accountInPortal(rid, auth.portalId)) bad(403, 'Access account is not active in this portal');
        access.add(rid);
      }
      const existing = db.prepare('SELECT * FROM media WHERE id = ?').get(id);
      if (existing && (existing.owner_account_id !== auth.accountId || existing.portal_id !== auth.portalId)) bad(403, 'Media id belongs to another account');
      if (existing && existing.status === 'ready' && existing.declared_size === declaredSize) {
        for (const a of access) db.prepare('INSERT OR IGNORE INTO media_access(media_id, account_id) VALUES (?, ?)').run(id, a);
        return sendJson(res, 200, { id, status: 'ready', received: existing.size });
      }
      const file = path.join(MEDIA_DIR, `${id}.enc`);
      try { fs.rmSync(file, { force: true }); } catch { /* ignore */ }
      db.exec('BEGIN IMMEDIATE');
      try {
        if (existing) {
          db.prepare("UPDATE media SET declared_size = ?, size = 0, sha256 = NULL, status = 'uploading', created_at = ? WHERE id = ?").run(declaredSize, nowMs(), id);
          db.prepare('DELETE FROM media_access WHERE media_id = ?').run(id);
        } else {
          db.prepare("INSERT INTO media(id, portal_id, owner_account_id, declared_size, size, status, created_at) VALUES (?, ?, ?, ?, 0, 'uploading', ?)").run(id, auth.portalId, auth.accountId, declaredSize, nowMs());
        }
        const ins = db.prepare('INSERT OR IGNORE INTO media_access(media_id, account_id) VALUES (?, ?)');
        for (const a of access) ins.run(id, a);
        db.exec('COMMIT');
      } catch (e) {
        db.exec('ROLLBACK');
        throw e;
      }
      return sendJson(res, 201, { id, status: 'uploading', received: 0 });
    }
    if ((m = p.match(/^\/api\/v1\/media\/([^/]+)\/chunk$/)) && method === 'PUT') {
      const media = db.prepare('SELECT * FROM media WHERE id = ?').get(m[1]);
      if (!media) bad(404, 'Upload not found');
      if (media.owner_account_id !== auth.accountId || media.portal_id !== auth.portalId) bad(403, 'Not your upload');
      if (media.status !== 'uploading') bad(409, 'Upload is not open');
      const offset = Number.parseInt(url.searchParams.get('offset') || '', 10);
      if (!Number.isInteger(offset) || offset !== media.size) bad(409, `Expected offset ${media.size}`);
      const buf = await readBody(req, CHUNK_LIMIT);
      if (!buf.length) bad(400, 'Empty chunk');
      if (media.size + buf.length > media.declared_size) bad(413, 'Upload exceeds declared size');
      const file = path.join(MEDIA_DIR, `${media.id}.enc`);
      const fd = fs.openSync(file, offset === 0 ? 'w' : 'r+');
      try { fs.writeSync(fd, buf, 0, buf.length, offset); } finally { fs.closeSync(fd); }
      const newSize = media.size + buf.length;
      db.prepare('UPDATE media SET size = ? WHERE id = ?').run(newSize, media.id);
      return sendJson(res, 200, { received: newSize });
    }
    if ((m = p.match(/^\/api\/v1\/media\/([^/]+)\/finalize$/)) && method === 'POST') {
      const media = db.prepare('SELECT * FROM media WHERE id = ?').get(m[1]);
      if (!media) bad(404, 'Upload not found');
      if (media.owner_account_id !== auth.accountId || media.portal_id !== auth.portalId) bad(403, 'Not your upload');
      const body = await readJson(req);
      if (media.status === 'ready') return sendJson(res, 200, { id: media.id, status: 'ready' });
      if (media.status !== 'uploading') bad(409, 'Upload is not open');
      if (media.size !== media.declared_size) bad(409, `Upload incomplete: ${media.size}/${media.declared_size} bytes`);
      const expected = typeof body.sha256 === 'string' ? body.sha256.toLowerCase() : '';
      if (!/^[0-9a-f]{64}$/.test(expected)) bad(400, 'sha256 is required');
      const file = path.join(MEDIA_DIR, `${media.id}.enc`);
      const actual = await new Promise((resolve, reject) => {
        const h = crypto.createHash('sha256');
        const s = fs.createReadStream(file);
        s.on('data', (c) => h.update(c));
        s.on('error', reject);
        s.on('end', () => resolve(h.digest('hex')));
      });
      if (!safeEqual(actual, expected)) {
        try { fs.rmSync(file, { force: true }); } catch { /* ignore */ }
        db.prepare("UPDATE media SET size = 0, status = 'uploading' WHERE id = ?").run(media.id);
        bad(422, 'Checksum mismatch. Upload again.');
      }
      db.prepare("UPDATE media SET sha256 = ?, status = 'ready' WHERE id = ?").run(actual, media.id);
      return sendJson(res, 200, { id: media.id, status: 'ready' });
    }
    if ((m = p.match(/^\/api\/v1\/media\/([^/]+)\/access$/)) && method === 'POST') {
      const media = db.prepare('SELECT * FROM media WHERE id = ?').get(m[1]);
      if (!media) bad(404, 'Media not found');
      if (media.owner_account_id !== auth.accountId || media.portal_id !== auth.portalId) bad(403, 'Only the owner can share this media');
      if (media.status !== 'ready') bad(409, 'Media is not ready');
      const body = await readJson(req);
      if (!Array.isArray(body.accountIds) || body.accountIds.length > 64) bad(400, 'accountIds is invalid');
      const ins = db.prepare('INSERT OR IGNORE INTO media_access(media_id, account_id) VALUES (?, ?)');
      for (const a of body.accountIds) {
        const rid = uuidLike(a, 'accountId');
        if (!accountInPortal(rid, auth.portalId)) bad(403, 'Account is not active in this portal');
        ins.run(media.id, rid);
      }
      return sendJson(res, 200, { ok: true });
    }
    if ((m = p.match(/^\/api\/v1\/media\/([^/]+)$/)) && method === 'GET') {
      const media = db.prepare('SELECT * FROM media WHERE id = ?').get(m[1]);
      if (!media) bad(404, 'Media not found');
      const access = db.prepare('SELECT 1 AS ok FROM media_access WHERE media_id = ? AND account_id = ?').get(media.id, auth.accountId);
      if (!access || media.portal_id !== auth.portalId) bad(403, 'No access to this media');
      if (media.status !== 'ready') bad(409, 'Media is not ready');
      const file = path.join(MEDIA_DIR, `${media.id}.enc`);
      if (!fs.existsSync(file)) bad(404, 'Media file is missing');
      const stat = fs.statSync(file);
      res.writeHead(200, {
        'content-type': 'application/octet-stream',
        'content-length': stat.size,
        'x-agri-sha256': media.sha256 || '',
        'cache-control': 'no-store',
        'x-content-type-options': 'nosniff',
      });
      const s = fs.createReadStream(file);
      s.on('error', () => res.destroy());
      s.pipe(res);
      return;
    }

    bad(404, 'Not found');
  } catch (e) {
    const status = e instanceof HttpError ? e.status : (e.status || 500);
    if (status >= 500) console.error('[error]', req.method, p, e);
    if (res.headersSent) { res.destroy(); return; }
    sendJson(res, status, { error: status >= 500 ? 'Server error' : e.message });
  }
});

function envelopeJson(e) {
  return {
    seq: e.seq, id: e.id, portalId: e.portal_id, logicalId: e.logical_id,
    senderAccountId: e.sender_account_id, senderDeviceId: e.sender_device_id,
    recipientAccountId: e.recipient_account_id, recipientDeviceId: e.recipient_device_id,
    cipherType: e.cipher_type, ciphertext: e.ciphertext,
    sentAt: e.sent_at, createdAt: e.created_at, deliveredAt: e.delivered_at, readAt: e.read_at,
  };
}

// ---------- WebSocket server ----------
const wss = new WebSocketServer({ noServer: true, maxPayload: 64 * 1024 });

server.on('upgrade', (req, socket, head) => {
  let url;
  try { url = new URL(req.url, 'http://localhost'); } catch { socket.destroy(); return; }
  if (url.pathname !== '/ws') { socket.write('HTTP/1.1 404 Not Found\r\n\r\n'); socket.destroy(); return; }
  if (!allow(`ws:${clientIp(req)}`, 180, 60_000)) { socket.write('HTTP/1.1 429 Too Many Requests\r\n\r\n'); socket.destroy(); return; }
  const device = authenticate(req);
  if (!device) { socket.write('HTTP/1.1 401 Unauthorized\r\n\r\n'); socket.destroy(); return; }
  wss.handleUpgrade(req, socket, head, (ws) => wss.emit('connection', ws, req, device));
});

wss.on('connection', (ws, req, device) => {
  const meta = { deviceId: device.id, accountId: device.account_id, portalId: device.portal_id, shareOnline: false, shareLastSeen: false };
  wsMeta.set(ws, meta);
  if (!connections.has(device.id)) connections.set(device.id, new Set());
  connections.get(device.id).add(ws);
  ws.isAlive = true;
  ws.on('pong', () => { ws.isAlive = true; });
  ws.on('message', (raw) => {
    if (raw.length > 32 * 1024) return;
    let msg;
    try { msg = JSON.parse(raw.toString('utf8')); } catch { return; }
    if (!msg || typeof msg !== 'object' || typeof msg.type !== 'string') return;
    if (!allow(`wsmsg:${device.id}`, 900, 60_000)) return;
    const m = wsMeta.get(ws);
    if (!m) return;
    if (msg.type === 'typing') {
      const to = typeof msg.toAccountId === 'string' ? msg.toAccountId : '';
      if (!to || to === m.accountId || !accountInPortal(to, m.portalId)) return;
      sendToAccount(to, { type: 'typing', fromAccountId: m.accountId, typing: !!msg.typing, at: nowMs() });
    } else if (msg.type === 'presence_set') {
      const wasOnline = m.shareOnline;
      m.shareOnline = !!msg.shareOnline;
      m.shareLastSeen = !!msg.shareLastSeen;
      if (wasOnline || m.shareOnline) broadcastPresence(m.portalId, m.accountId, { online: accountOnline(m.accountId), force: true });
    } else if (msg.type === 'ping') {
      sendWs(ws, { type: 'pong', at: nowMs() });
    }
  });
  ws.on('close', () => {
    const m = wsMeta.get(ws);
    const set = connections.get(device.id);
    if (set) {
      set.delete(ws);
      if (!set.size) connections.delete(device.id);
    }
    if (m && m.shareOnline) {
      broadcastPresence(m.portalId, m.accountId, {
        online: accountOnline(m.accountId), force: true,
        ...(m.shareLastSeen ? { lastSeen: nowSec() } : {}),
      });
    }
    wsMeta.delete(ws);
  });
  ws.on('error', () => { /* close handler cleans up */ });

  const onlineAccounts = new Set();
  for (const set of connections.values()) {
    for (const other of set) {
      const om = wsMeta.get(other);
      if (om && om.portalId === device.portal_id && om.shareOnline) onlineAccounts.add(om.accountId);
    }
  }
  sendWs(ws, { type: 'ready', portalId: device.portal_id, accountId: device.account_id, deviceId: device.id, serverTime: nowMs(), onlineAccounts: [...onlineAccounts] });
});

const heartbeat = setInterval(() => {
  for (const ws of wss.clients) {
    if (ws.isAlive === false) { try { ws.terminate(); } catch { /* ignore */ } continue; }
    ws.isAlive = false;
    try { ws.ping(); } catch { /* ignore */ }
  }
}, 30_000);
heartbeat.unref();

let backupTimer = null;
function scheduleBackups() {
  const doBackup = () => {
    try { const dir = runBackup(db, DATA_DIR); console.log('[backup]', dir); }
    catch (e) { console.error('[backup] failed:', e.message); }
  };
  setTimeout(doBackup, 60_000).unref();
  backupTimer = setInterval(doBackup, 24 * 60 * 60 * 1000);
  backupTimer.unref();
}

scheduleBackups();
server.listen(PORT, HOST, () => {
  console.log(`AGRI relay listening on http://${HOST}:${PORT}`);
  console.log(`Data directory: ${DATA_DIR}`);
  console.log('Portals are created on first join. Admin endpoints require x-admin-token (data/admin-token.txt or AGRI_ADMIN_TOKEN).');
});

function shutdown() {
  console.log('Shutting down...');
  clearInterval(heartbeat);
  if (backupTimer) clearInterval(backupTimer);
  for (const ws of wss.clients) { try { ws.close(1001, 'Server shutting down'); } catch { /* ignore */ } }
  wss.close(() => server.close(() => { try { db.close(); } catch { /* ignore */ } process.exit(0); }));
  setTimeout(() => process.exit(0), 3000).unref();
}
process.on('SIGTERM', shutdown);
process.on('SIGINT', shutdown);
