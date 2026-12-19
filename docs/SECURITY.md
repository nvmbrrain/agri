# AGRI Security Model and Notes

This document describes what AGRI protects, what the relay can see, and what it does not protect against. Read it before trusting AGRI with sensitive conversations.

## Goals

1. The relay must not be able to read message bodies, captions, reply previews, reaction payloads, filenames, media contents or media decryption keys.
2. A portal must be isolated from every other portal: no shared contacts, devices, messages, media or presence.
3. People who know the same portal password must be able to find each other without invites, QR codes, phone numbers or a public directory.
4. Chat history must be permanent on the device, and users must be able to export their own copy.
5. Use standard cryptography only. No custom cipher design.

## Non-goals

- Anonymity. The relay sees account names, avatars, device names, public keys, IP addresses, timing and message-envelope sizes.
- Protecting against a compromised phone, malicious keyboard, screen recorder, rooted device or someone who knows the portal password or app-lock PIN.
- Hiding the fact that two devices talk to the same relay.
- Multi-device synchronized history. Each device has its own Signal identity and local database.

## Cryptography

| Layer | Mechanism |
| --- | --- |
| Key agreement and messaging | `org.signal:libsignal-android` 0.86.5. Pairwise Signal sessions per sender/recipient device using X3DH with signed prekeys, Kyber post-quantum prekeys and the Double Ratchet. |
| Last-resort prekeys | One-time prekey material is not issued by the relay; signed prekey and Kyber prekey are used as last-resort keys with a store-side reuse guard. |
| Media | Fresh random AES-256-GCM key and 96-bit IV per file on the sending device. Ciphertext blobs are uploaded to the relay. The key, IV, filename, MIME type and thumbnail are sent only inside the Signal-encrypted message payload. |
| Local database | SQLCipher (Room) with a random 256-bit passphrase generated on device and wrapped by Android Keystore (AES-GCM). |
| Local secrets | Android Keystore-backed AES-GCM values: database passphrase, session tokens, app-lock salt/hash. |
| Portal derivation | PBKDF2-HMAC-SHA256, 210,000 iterations, salt `AGRI-Portal-Key-v1`. `portalId = SHA-256("AGRI-PORTAL-ID-v1" + key)`; `portalAuth = HMAC-SHA256(key, "AGRI-PORTAL-AUTH-v1")`; local verifier = HMAC with `AGRI-PORTAL-VERIFY-v1`. |
| Portal authentication | The relay stores only a SHA-256 hash of `portalAuth` and compares it in constant time. The raw password and raw key never leave the device. |
| Device authentication | Random 256-bit bearer token per device. Stored hashed on the relay, encrypted with Keystore on the device. Rotation is supported. |
| Export | ZIP with AES-256 password encryption (zip4j) or an explicitly confirmed plaintext ZIP. Archive structure and file count are verified after creation. |

### Portal proof details

Because the portal id is derived from the password, the relay can test whether a submitted proof is valid for a portal. A weak password can therefore be brute-forced offline if an attacker obtains `portalId` and a verifier, or online through the join endpoint if rate limits are bypassed. Use long, random, uncommon portal passwords (at least 16 characters) and share them over a trusted channel.

Two different passwords produce different portal ids with overwhelming probability. The relay treats them as unrelated portals.

## What the relay stores

- `portals`: portal id, hash of portal auth proof, creation time.
- `accounts`: account id, portal id, display name, role, optional avatar, active flag, timestamps.
- `devices`: device id, account id, portal id, device name, public identity key, registration id, public signed prekey + signature, public Kyber prekey + signature, hashed bearer token, timestamps, revocation time.
- `envelopes`: sender and recipient account/device ids, cipher type, base64 Signal ciphertext, delivery/read timestamps.
- `media`: media id, portal id, owner account id, declared/final size, SHA-256 of ciphertext, status, ACL rows per account.
- Encrypted media blobs on disk.

The relay never receives: raw portal password, portal key, private identity keys, session keys, plaintext message bodies, captions, filenames, MIME types inside messages, media keys/IVs, sticker pixels, decrypted search indexes or export passwords.

## What the relay can observe

- Portal IDs (pseudonymous but derived from passwords), account display names and avatars.
- Which accounts and devices belong to a portal, device names, public keys and IP addresses.
- When envelopes and media are uploaded, downloaded, delivered and read.
- Approximate envelope and media sizes.
- Contact graph within a portal (who messages whom).

## Android app protections

- **Release builds require HTTPS** for the relay. Debug builds permit cleartext for local testing only.
- **No backups:** `android:allowBackup="false"`, `dataExtractionRules` exclude app data from cloud and device transfer.
- **Screen capture:** disabled on the activity via FLAG_SECURE.
- **FileProvider:** shares decrypted files only through a scoped content URI with temporary read permission.
- **App lock:** optional 4-digit PIN stored as a salted PBKDF2 hash (120,000 iterations) in Keystore-encrypted storage; optional biometric or device-credential unlock via AndroidX Biometric. Lock activates when the app goes to the background.
- **Permanent history:** no unsend, delete-for-everyone or expiry logic exists.
- **Remote revoke:** an account can revoke its other devices; the admin can revoke any device. A revoked device receives `blocked` and is rejected on reconnect.
- **Link previews:** URLs found in messages are fetched from the user's device to extract metadata. Message text is not sent to any preview service.
- **Sticker creation:** runs fully on device; no image leaves the device unencrypted.

## Threat analysis summary

| Threat | Mitigation | Residual risk |
| --- | --- | --- |
| Curious relay operator | Signal E2EE, encrypted media, hashed portal auth, hashed tokens | Metadata and traffic analysis remain visible |
| Relay database theft | No plaintext messages, media keys or passwords stored | Weak portal passwords may be guessed; metadata leaks |
| Network attacker | TLS required in release, Signal E2EE on top | None for message content; traffic analysis remains |
| Lost phone without app lock | SQLCipher key wrapped by Keystore, no backups | A device unlock bypass or unlocked phone exposes history; app lock is optional |
| Lost phone with app lock | PIN + Keystore, remote device revoke | Offline PIN guessing is rate-limited by PBKDF2 but a 4-digit PIN is weak; use a strong device lock |
| Another portal member | Isolated portal ids and per-portal accounts | Anyone with the password can join and read future messages; there is no member approval |
| Replay or tampering | Signal Protocol integrity and ratchet | Relay can drop, delay or reorder envelopes (availability only) |
| Malicious shared file | Files are opaque bytes, opened by other apps only when the user chooses | Malicious content risk is the same as any messenger |

## Operational checklist

- Deploy behind TLS; use HSTS at the proxy.
- Set a strong `AGRI_ADMIN_TOKEN` or protect `data/admin-token.txt`.
- Restrict data directory permissions to the relay user.
- Back up `<data>/agri.db` and `<data>/media/` together and encrypt backups at rest.
- Monitor disk usage; media grows with usage.
- Run `cd server && npm test` after server changes.
- Run `npm audit` in `server/` and rebuild the app when libsignal or SQLCipher updates are released.

## Testing status and honest caveats

- Backend logic is covered by automated tests (`npm test`, 51 checks).
- The Android project compiles into debug and release APKs.
- **No physical Android device or emulator was available during this build.** End-to-end Signal sessions between two phones, media transfer, push-free notification behavior, biometrics, permission prompts, share-sheet handoff, sticker cutout quality and UI layout have not been exercised at runtime. Treat this as a release candidate: test with two real devices, verify safety fingerprints, try offline sending, rotate the portal password if a device is lost, and review this document before relying on AGRI for sensitive conversations.
- libsignal is licensed under AGPL-3.0. If you distribute modified builds of the app, review the AGPL obligations, including source availability requirements.

## Reporting security issues

Do not open a public issue with exploit details. Contact the repository owner privately through GitHub and allow time for a fix before disclosure.
