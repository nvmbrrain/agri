# AGRI

AGRI is a native Android private messaging app with its own self-hosted relay. It uses password portals instead of invites, end-to-end encryption with the official Signal Protocol, encrypted media, permanent local chat history, full-text local search, and downloadable verified chat exports.

- **App:** Kotlin, Jetpack Compose, MVVM, Room + SQLCipher, Hilt, Coroutines/Flow, WorkManager, Android Keystore, `org.signal:libsignal-android`.
- **Relay:** Node.js 22.5+, built-in `node:sqlite` + WebSocket (`ws`). No external database or cloud service.

## Features

- **Password portals.** Type a shared password and the app derives a portal id on the device. Everyone with the same password joins the same private inbox and appears automatically. A different password opens a different, isolated portal with its own accounts, devices, contacts, messages and media. The raw password is never sent to the server; only a one-way proof is sent.
- **Server address change.** In Settings, point a saved portal at a new address of the same relay (for example after a tunnel address change). The password, account, device keys, inbox and local history stay the same.
- **End-to-end encryption.** Pairwise Signal sessions (X3DH, Kyber post-quantum prekeys, Double Ratchet) encrypt message bodies, captions, reply previews, reaction payloads, media keys and file names. The relay only stores ciphertext envelopes.
- **Media.** Photos, videos, documents, audio and voice notes are compressed/prepared on device, encrypted with a per-file AES-256-GCM key and IV, uploaded in chunks, and decrypted only on the recipient's device. Voice notes support a waveform, play/pause, speed (1x/1.5x/2x) and press-hold recording with slide-up cancel.
- **Reactions.** ❤️ 😂 👍 🔥 😢 🙏 🥀 😭
- **Custom stickers.** Turn any gallery image into a sticker. Optional edge flood-fill removes a similar-colored background, the image is cropped and saved as a 512×512 transparent PNG, then sent as an encrypted sticker message. Stickers are saved locally and can be reused or saved from incoming messages.
- **Permanent history.** No unsend, no delete-for-everyone and no disappearing messages. Messages stay in local history until app data is cleared.
- **Search.** Local, decrypted search across words, captions, file names and shared URLs, with per-chat filters and any/7-day/30-day/custom date ranges.
- **Export.** Export all conversations or one conversation, text and media or text only, with date ranges. Creates a verified ZIP, password-protected with AES-256 (optional plaintext export requires explicit confirmation), then saves through Android's file picker.
- **Privacy controls.** Read receipts, typing indicators, online status, last seen, notification previews, lock-screen privacy and app lock (4-digit PIN + optional biometric unlock).
- **Security tools.** Safety fingerprints for your identity and each friend, active device list with remote revoke, and server-side revocation.
- **Appearance.** Accent colors, chat wallpapers, font scale and pure black mode.
- **Sharing.** Appears in Android's share sheet for text, images, videos, audio and documents.
- **No Google account.** No Google Sign-In, Firebase, FCM, public directory, QR invites or phone-number lookup.

## Repository layout

```
app/                 Android application
server/              Self-hosted AGRI relay (Node.js)
docs/DEPLOYMENT.md   Relay deployment and operations
docs/SECURITY.md     Security model, limitations and review notes
THIRD_PARTY_NOTICES.md
```

## Build the Android app

Requirements: JDK 17, Android SDK platform 35 and build-tools 35, and Android Gradle Plugin 8.7.3 (configured in the project).

```bash
# Debug build (allows cleartext HTTP for local relay testing)
./gradlew assembleDebug

# Release build pointed at your relay
./gradlew assembleRelease -PagriServerUrl=https://chat.example.com
```

`-PagriServerUrl` sets the default relay address shown on the "Create your private profile" screen. Users can also type a different relay address there. Release builds require HTTPS at runtime; debug builds allow HTTP for local testing.

The APK is written to `app/build/outputs/apk/debug/app-debug.apk` or `app/build/outputs/apk/release/app-release.apk`.

### Release signing

Create `keystore.properties` in the project root (it is gitignored):

```properties
storeFile=agri-release.jks
storePassword=...
keyAlias=agri
keyPassword=...
```

Without this file the release build falls back to debug signing. Debug-signed APKs are not suitable for production updates or public distribution.

## Run the relay

Requirements: Node.js 22.5 or newer.

```bash
cd server
npm install
npm start
```

By default the relay listens on port `8787`. Data (SQLite database, media blobs, backups, admin token) is stored in `server/data/`. See [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md) for environment variables, HTTPS, backups and admin operations.

Run backend tests:

```bash
cd server
npm test
```

## Testing

- Backend: `cd server && npm test` runs 51 checks covering portals, isolation, contacts, E2EE-only relay, WebSocket delivery, receipts, typing/presence isolation, chunked media + ACLs, token rotation and admin revocation.
- Android: the project builds with `./gradlew assembleDebug` and `./gradlew assembleRelease`. Real-device behavior (Signal sessions between two phones, media transfer, notifications, biometrics, Android background limits) must be tested on physical devices before production use; no emulator or device was available in the build environment.

## Known limitations

- A password portal is private, not anonymous. Anyone with the password can join and read future messages.
- Weak passwords can be guessed offline from the portal id. Use long, uncommon passwords shared over a trusted channel.
- Background notifications depend on Android battery settings. Without FCM, use the optional foreground "Private connection" service and allow AGRI to run without battery restrictions.
- Changing the portal password does not re-key existing accounts; a new password creates a new portal.
- Only the server administrator can revoke the device currently in use.
- A new device joins as a new member and does not automatically receive earlier history.
- A compromised device, malicious keyboard or rooted phone is outside the threat model.

See [docs/SECURITY.md](docs/SECURITY.md) before relying on AGRI for sensitive conversations.

## License and third-party software

AGRI uses `org.signal:libsignal-android`, licensed under AGPL-3.0. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
