# AGRI Relay Deployment

The relay is a single Node.js process with built-in SQLite (`node:sqlite`). It stores only portal auth hashes, public device keys, accounts, encrypted message envelopes and encrypted media blobs.

## Requirements

- Node.js 22.5 or newer (tested on Node 24)
- A persistent disk for the data directory
- HTTPS in front of the relay (Caddy, Nginx or another TLS reverse proxy). Release builds of AGRI refuse non-HTTPS relay URLs.
- WebSocket upgrade support on the same host and port

## Quick start

```bash
cd server
npm install --omit=dev
AGRI_DATA_DIR=/var/lib/agri PORT=8787 node src/server.js
```

Check health:

```bash
curl https://chat.example.com/health
# {"ok":true,"service":"agri","time":...,"version":"1.1.0","model":"password-portals"}
```

## Environment variables

| Variable | Default | Purpose |
| --- | --- | --- |
| `PORT` | `8787` | HTTP/WebSocket listen port |
| `HOST` | `0.0.0.0` | Bind address; put a TLS proxy in front |
| `AGRI_DATA_DIR` (or `DATA_DIR`) | `server/data` | Database, media, backups and admin token |
| `AGRI_ADMIN_TOKEN` (or `ADMIN_TOKEN`) | generated | Admin API bearer token. If unset, a random token is written to `<data>/admin-token.txt` with mode 600. |
| `AGRI_MAX_MEDIA_BYTES` | `314572800` (300 MB) | Maximum size of one encrypted media file |

The admin token is only for the `/admin/*` endpoints. Keep it out of the Android app and out of source control.

## Reverse proxy examples

### Caddy

```caddyfile
chat.example.com {
    reverse_proxy 127.0.0.1:8787
}
```

Caddy proxies WebSocket upgrades automatically and obtains TLS certificates.

### Nginx

```nginx
server {
    listen 443 ssl;
    server_name chat.example.com;
    ssl_certificate     /etc/letsencrypt/live/chat.example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/chat.example.com/privkey.pem;
    client_max_body_size 4m;

    location / {
        proxy_pass http://127.0.0.1:8787;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_read_timeout 120s;
    }
}
```

Media chunks are limited to 2 MB per request, so a 4 MB `client_max_body_size` is sufficient. Adjust the proxy timeout if you expect long-lived WebSocket connections.

### systemd unit

```ini
[Unit]
Description=AGRI private messaging relay
After=network.target

[Service]
User=agri
WorkingDirectory=/opt/agri/server
ExecStart=/usr/bin/node src/server.js
Environment=PORT=8787
Environment=AGRI_DATA_DIR=/var/lib/agri
Restart=on-failure
NoNewPrivileges=true
ProtectSystem=strict
ReadWritePaths=/var/lib/agri

[Install]
WantedBy=multi-user.target
```

## Data directory

```
<data>/agri.db            SQLite database (WAL mode)
<data>/agri.db-wal, -shm  SQLite write-ahead log files
<data>/media/             Encrypted media blobs
<data>/backups/           Backup archives created by the backup script
<data>/admin-token.txt    Generated admin token (if not set by environment)
```

Back up the database together with the media directory. Use the built-in backup script:

```bash
cd server
AGRI_DATA_DIR=/var/lib/agri npm run backup
```

The backup script uses SQLite's online backup API for a consistent snapshot and writes a timestamped archive under `backups/`. Copy backups off the server and restrict access: they contain ciphertext and metadata, not message plaintext or private keys.

## Admin API

All admin calls need the `x-admin-token` header.

```bash
# List portal accounts and devices
curl -H "x-admin-token: $ADMIN_TOKEN" https://chat.example.com/admin/accounts

# Revoke a device (use the device id from the list)
curl -X POST -H "x-admin-token: $ADMIN_TOKEN" \
  https://chat.example.com/admin/devices/<deviceId>/revoke

# Replace an account avatar (base64 image payload)
curl -X POST -H "x-admin-token: $ADMIN_TOKEN" -H "Content-Type: application/json" \
  -d '{"avatarB64":"..."}' https://chat.example.com/admin/accounts/<accountId>/avatar
```

An account can revoke its own other devices through the app (`GET /api/v1/devices`, `POST /api/v1/devices/<id>/revoke`), but not the device making the request. Use the admin endpoint when a lost device must be revoked and no other device is available.

## Password portals

- Portals are created on the first successful join with a password. No invites or bootstrap tokens are needed.
- The Android client derives `portalId = SHA-256("AGRI-PORTAL-ID-v1" + PBKDF2-HMAC-SHA256(password, "AGRI-Portal-Key-v1", 210000))` and sends the portal id plus an HMAC proof. The server stores only a hash of the proof.
- Everyone who derives the same `portalId` with the correct proof joins the same portal and gets a separate account/device with fresh Signal keys.
- A different password produces a different portal id and a completely separate account namespace.
- If a password leaks, create a new portal with a new password and share it with your friends. There is no in-place password change.

## Media and limits

- Envelopes are limited to about 900 KB of base64 ciphertext.
- Media uploads use `POST /api/v1/media/init`, chunk uploads and `POST /api/v1/media/<id>/complete`, then the encrypted reference is sent inside a Signal message.
- Media downloads require an ACL entry for the recipient account and a valid device token.
- Request rate limiting is in-memory per IP. For a public deployment put a rate limiter at the proxy as well.

## Upgrades and security

- Run behind TLS only. Never expose plain HTTP to the internet for release clients.
- Restrict filesystem permissions on the data directory to the relay user.
- Review `docs/SECURITY.md` and run `npm test` before deploying changes.
- Run `npm audit` for the relay dependencies (`ws`) and rebuild the Android app when Signal library updates are available.
