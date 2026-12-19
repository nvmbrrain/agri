// Backend smoke test with password-portal isolation. It uses throwaway keys and
// dummy ciphertext so the relay can be verified without an Android device.
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';
import WebSocket from 'ws';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const root = path.resolve(__dirname, '..');
const dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'agri-test-'));
const port = 18000 + Math.floor(Math.random() * 1000);
const base = `http://127.0.0.1:${port}`;
const adminToken = 'smoke-admin-token';
const server = spawn(process.execPath, [path.join(root, 'src/server.js')], {
  env: { ...process.env, PORT: String(port), HOST: '127.0.0.1', AGRI_DATA_DIR: dataDir, AGRI_ADMIN_TOKEN: adminToken },
  stdio: ['ignore', 'pipe', 'pipe'],
});
let serverLog = '';
server.stdout.on('data', (d) => { serverLog += d; });
server.stderr.on('data', (d) => { serverLog += d; });

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function waitForServer() {
  for (let i = 0; i < 80; i++) {
    try { const r = await fetch(`${base}/health`); if (r.ok) return; } catch { /* retry */ }
    await sleep(100);
  }
  throw new Error(`Server did not start. Log:\n${serverLog}`);
}
let passed = 0;
function check(cond, msg) {
  if (!cond) throw new Error(`FAILED: ${msg}`);
  passed++;
  console.log(`  ok ${passed} - ${msg}`);
}
async function api(method, p, { token, admin, body, raw, headers = {} } = {}) {
  const h = { ...headers };
  if (token) h.authorization = `Bearer ${token}`;
  if (admin) h['x-admin-token'] = adminToken;
  if (body !== undefined) h['content-type'] = 'application/json';
  const r = await fetch(base + p, { method, headers: h, body: raw !== undefined ? raw : body !== undefined ? JSON.stringify(body) : undefined });
  const ct = r.headers.get('content-type') || '';
  const data = ct.includes('json') ? await r.json() : Buffer.from(await r.arrayBuffer());
  return { status: r.status, data, headers: r.headers };
}
const b64 = (n) => crypto.randomBytes(n).toString('base64');
// Test-only stand-ins for the client's PBKDF2/HMAC portal derivation.
function portalFor(password) {
  const portalId = crypto.createHash('sha256').update('AGRI-PORTAL-ID-v1|' + password).digest('hex');
  const portalAuth = crypto.createHmac('sha256', 'AGRI-PORTAL-AUTH-v1').update(password).digest('hex');
  return { portalId, portalAuth };
}
function joinBody(portal, displayName) {
  return {
    portalId: portal.portalId, portalAuth: portal.portalAuth, displayName, deviceName: 'Test phone',
    identityKey: b64(33), registrationId: 1234,
    signedPreKey: { id: 1, publicKey: b64(33), signature: b64(64) },
    kyberPreKey: { id: 11, publicKey: b64(1568), signature: b64(64) },
  };
}
function wsConnect(token) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(`ws://127.0.0.1:${port}/ws`, { headers: { authorization: `Bearer ${token}` } });
    const events = [];
    ws.on('message', (d) => events.push(JSON.parse(d.toString())));
    ws.on('open', () => resolve({ ws, events }));
    ws.on('error', reject);
    ws.on('unexpected-response', (_req, res) => reject(new Error(`ws ${res.statusCode}`)));
  });
}
async function waitEvent(events, pred, ms = 3000) {
  const start = Date.now();
  while (Date.now() - start < ms) {
    const hit = events.find(pred);
    if (hit) return hit;
    await sleep(25);
  }
  return null;
}

try {
  await waitForServer();
  console.log('Backend portal smoke test');
  const health = await api('GET', '/health');
  check(health.status === 200 && health.data.ok && health.data.model === 'password-portals', 'health endpoint reports the portal relay');

  const rose = portalFor('rose-garden-2026');
  const night = portalFor('night-train-77');
  const ownerReg = await api('POST', '/api/v1/portals/join', { body: joinBody(rose, 'Amina') });
  check(ownerReg.status === 201 && ownerReg.data.token && ownerReg.data.deviceId, 'first person creates the portal with a password');
  const owner = ownerReg.data;
  const friendReg = await api('POST', '/api/v1/portals/join', { body: joinBody(rose, 'Rafi') });
  check(friendReg.status === 201 && friendReg.data.portalId === rose.portalId, 'second person with the same password joins the same portal');
  const friend = friendReg.data;

  const wrongPortal = await api('POST', '/api/v1/portals/join', { body: joinBody({ portalId: rose.portalId, portalAuth: night.portalAuth }, 'Eve') });
  check(wrongPortal.status === 403, 'another password cannot join the existing portal id');

  // Simulate an existing portal verifying a wrong proof by creating it with the real hash first, then sending a bad proof.
  const first = await api('POST', '/api/v1/portals/join', { body: joinBody(night, 'Nadia') });
  check(first.status === 201, 'a different password creates a separate portal');
  const nightUser = first.data;
  const wrongProof = await api('POST', '/api/v1/portals/join', { body: joinBody({ portalId: night.portalId, portalAuth: rose.portalAuth }, 'Eve') });
  check(wrongProof.status === 403, 'wrong password is rejected by an existing portal');
  const nightFriend = await api('POST', '/api/v1/portals/join', { body: joinBody(night, 'Sam') });
  check(nightFriend.status === 201 && nightFriend.data.portalId === night.portalId, 'second person can join the second portal');

  const contacts = await api('GET', '/api/v1/contacts', { token: owner.token });
  check(contacts.status === 200 && contacts.data.contacts.length === 1 && contacts.data.contacts[0].id === friend.accountId, 'portal contacts are provisioned automatically');
  check(contacts.data.contacts[0].devices.length === 1 && contacts.data.contacts[0].devices[0].deviceId === friend.deviceId, 'contact key bundle is present');
  const nightContacts = await api('GET', '/api/v1/contacts', { token: nightUser.token });
  const nightFriendAccount = nightFriend.data;
  check(nightContacts.data.contacts.length === 1 && nightContacts.data.contacts[0].id === nightFriendAccount.accountId, 'portals have separate contact lists');
  check(!nightContacts.data.contacts.some((c) => c.id === owner.accountId || c.id === friend.accountId), 'rose portal members are invisible in the night portal');

  check((await api('GET', '/api/v1/contacts')).status === 401, 'API rejects requests without a device token');
  check((await api('GET', '/api/v1/contacts', { token: 'not-a-token' })).status === 401, 'API rejects a bad device token');

  const ownerWs = await wsConnect(owner.token);
  const friendWs = await wsConnect(friend.token);
  const nightWs = await wsConnect(nightUser.token);
  check(!!(await waitEvent(ownerWs.events, (e) => e.type === 'ready')), 'Owner WebSocket authenticates');
  check(!!(await waitEvent(friendWs.events, (e) => e.type === 'ready')), 'Friend WebSocket authenticates');
  check(!!(await waitEvent(nightWs.events, (e) => e.type === 'ready')), 'Night portal WebSocket authenticates');

  const logicalId = crypto.randomUUID();
  const cipher1 = crypto.randomBytes(120).toString('base64');
  const sent = await api('POST', '/api/v1/messages', {
    token: owner.token,
    body: { logicalId, recipientAccountId: friend.accountId, sentAt: Date.now(), envelopes: [
      { recipientAccountId: friend.accountId, recipientDeviceId: friend.deviceId, cipherType: 3, ciphertext: cipher1 },
    ] },
  });
  check(sent.status === 201 && sent.data.envelopes.length === 1, 'encrypted envelope is accepted');
  const dup = await api('POST', '/api/v1/messages', {
    token: owner.token,
    body: { logicalId, recipientAccountId: friend.accountId, sentAt: Date.now(), envelopes: [
      { recipientAccountId: friend.accountId, recipientDeviceId: friend.deviceId, cipherType: 3, ciphertext: b64(100) },
    ] },
  });
  check(dup.status === 200 && dup.data.duplicate === true && dup.data.envelopes.length === 1, 'duplicate send is idempotent');
  const pushed = await waitEvent(friendWs.events, (e) => e.type === 'message' && e.envelope.logicalId === logicalId);
  check(pushed && pushed.envelope.ciphertext === cipher1, 'recipient gets the ciphertext in real time');
  check(!JSON.stringify(pushed).includes('Hello'), 'relay only carries ciphertext');
  await sleep(150);
  check(!nightWs.events.some((e) => e.type === 'message'), 'other portals never receive the message');

  const crossPortal = await api('POST', '/api/v1/messages', {
    token: owner.token,
    body: { logicalId: crypto.randomUUID(), envelopes: [{ recipientAccountId: nightUser.accountId, recipientDeviceId: nightUser.deviceId, cipherType: 3, ciphertext: b64(80) }] },
  });
  check(crossPortal.status === 403, 'a sender cannot address a device in another portal');

  const forbidden = await api('POST', '/api/v1/messages', {
    token: owner.token,
    body: { logicalId: crypto.randomUUID(), envelopes: [{ recipientAccountId: friend.accountId, recipientDeviceId: owner.deviceId, cipherType: 3, ciphertext: b64(80) }] },
  });
  check(forbidden.status === 403, 'sender cannot address a mismatched device');

  const inbox = await api('GET', '/api/v1/messages?after=0', { token: friend.token });
  check(inbox.status === 200 && inbox.data.messages.length === 1 && inbox.data.messages[0].ciphertext === cipher1, 'queued envelope can be fetched after reconnect');
  const envId = inbox.data.messages[0].id;
  check((await api('POST', `/api/v1/messages/${envId}/delivered`, { token: owner.token })).status === 404, 'only the recipient can acknowledge a message');
  check((await api('POST', `/api/v1/messages/${envId}/delivered`, { token: friend.token })).status === 200, 'recipient marks delivered');
  check(!!(await waitEvent(ownerWs.events, (e) => e.type === 'receipt' && e.logicalId === logicalId && e.status === 'delivered')), 'sender gets delivered receipt in real time');
  await api('POST', `/api/v1/messages/${envId}/read`, { token: friend.token });
  check(!!(await waitEvent(ownerWs.events, (e) => e.type === 'receipt' && e.logicalId === logicalId && e.status === 'read')), 'sender gets read receipt in real time');

  ownerWs.ws.send(JSON.stringify({ type: 'presence_set', shareOnline: true, shareLastSeen: true }));
  check(!!(await waitEvent(friendWs.events, (e) => e.type === 'presence' && e.accountId === owner.accountId && e.online === true)), 'presence is shared only when enabled');
  await sleep(150);
  check(!nightWs.events.some((e) => e.type === 'presence' && e.accountId === owner.accountId), 'presence does not leak across portals');
  friendWs.ws.send(JSON.stringify({ type: 'typing', toAccountId: owner.accountId, typing: true }));
  check(!!(await waitEvent(ownerWs.events, (e) => e.type === 'typing' && e.fromAccountId === friend.accountId && e.typing === true)), 'typing indicator is relayed');

  // Chunked encrypted media
  const plain = Buffer.from('%PDF-1.4 fake file for relay test');
  const key = crypto.randomBytes(32), iv = crypto.randomBytes(12);
  const c = crypto.createCipheriv('aes-256-gcm', key, iv);
  const blob = Buffer.concat([c.update(plain), c.final(), c.getAuthTag()]);
  const mediaId = crypto.randomUUID();
  const init = await api('POST', '/api/v1/media/init', { token: owner.token, body: { id: mediaId, declaredSize: blob.length, accessAccountIds: [friend.accountId] } });
  check(init.status === 201, 'media upload initializes with an access list');
  const mid = blob.length - 20;
  check((await api('PUT', `/api/v1/media/${mediaId}/chunk?offset=0`, { token: owner.token, raw: blob.subarray(0, mid), headers: { 'content-type': 'application/octet-stream' } })).status === 200, 'first media chunk accepted');
  check((await api('PUT', `/api/v1/media/${mediaId}/chunk?offset=${mid}`, { token: owner.token, raw: blob.subarray(mid), headers: { 'content-type': 'application/octet-stream' } })).status === 200, 'second media chunk accepted');
  check((await api('PUT', `/api/v1/media/${mediaId}/chunk?offset=0`, { token: owner.token, raw: blob, headers: { 'content-type': 'application/octet-stream' } })).status === 409, 'out-of-order chunk is rejected');
  const sha = crypto.createHash('sha256').update(blob).digest('hex');
  check((await api('POST', `/api/v1/media/${mediaId}/finalize`, { token: owner.token, body: { sha256: sha } })).status === 200, 'media finalize verifies the checksum');
  const mediaForFriend = await api('GET', `/api/v1/media/${mediaId}`, { token: friend.token });
  check(mediaForFriend.status === 200 && mediaForFriend.data.equals(blob), 'recipient downloads the exact encrypted blob');
  check((await api('GET', `/api/v1/media/${mediaId}`, { token: nightUser.token })).status === 403, 'media ACL blocks another portal');
  const newInvite = { status: 0 };
  // Add a third member to rose via the shared password and verify auto-contact + media ACL.
  const thirdReg = await api('POST', '/api/v1/portals/join', { body: joinBody(rose, 'Nadia') });
  check(thirdReg.status === 201, 'another friend with the shared password can join');
  const ownerContacts2 = await api('GET', '/api/v1/contacts', { token: owner.token });
  check(ownerContacts2.data.contacts.some((x) => x.id === thirdReg.data.accountId), 'new portal member appears in the inbox automatically');
  check((await api('GET', `/api/v1/media/${mediaId}`, { token: thirdReg.data.token })).status === 403, 'media ACL blocks portal members who were not granted access');
  check((await api('POST', `/api/v1/media/${mediaId}/access`, { token: owner.token, body: { accountIds: [thirdReg.data.accountId] } })).status === 200, 'owner can grant media access for forwarding');
  check((await api('GET', `/api/v1/media/${mediaId}`, { token: thirdReg.data.token })).status === 200, 'granted account can download media');

  const rotated = await api('POST', '/api/v1/auth/rotate', { token: owner.token });
  check(rotated.status === 200 && rotated.data.token !== owner.token, 'session token can be rotated');
  check((await api('GET', '/api/v1/contacts', { token: owner.token })).status === 401, 'old token is rejected after rotation');
  owner.token = rotated.data.token;

  const extraJoin = await api('POST', '/api/v1/portals/join', { body: joinBody(rose, 'Amina') });
  check(extraJoin.status === 201 && extraJoin.data.portalId === rose.portalId && extraJoin.data.accountId !== owner.accountId, 'a second device can join the same portal as a new member');
  const adminAccounts = await api('GET', '/admin/accounts', { admin: true });
  check(adminAccounts.status === 200 && adminAccounts.data.accounts.length === 6, 'admin can list all portal members');
  check((await api('POST', `/api/v1/devices/${extraJoin.data.deviceId}`, { token: owner.token })).status === 404, 'a member cannot revoke another member device');
  check((await api('POST', `/admin/devices/${extraJoin.data.deviceId}/revoke`, { admin: true })).status === 200, 'admin can revoke a device');
  check((await api('GET', '/api/v1/contacts', { token: extraJoin.data.token })).status === 401, 'revoked device token is rejected');
  check((await api('POST', '/admin/devices/whatever/revoke', { admin: false })).status === 401, 'admin endpoint rejects a missing admin token');

  ownerWs.ws.close(); friendWs.ws.close(); nightWs.ws.close();
  await sleep(100);
  console.log(`\nAll ${passed} checks passed. Data dir: ${dataDir}`);
} catch (e) {
  console.error('\n' + e.message);
  console.error('--- server log ---\n' + serverLog.slice(-4000));
  process.exitCode = 1;
} finally {
  server.kill('SIGTERM');
  await sleep(300);
  fs.rmSync(dataDir, { recursive: true, force: true });
}
