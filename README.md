# Nortix Talk+ (Android)

Multi-device end-to-end encrypted messenger with Secret Chats, 5 GB file sharing, WebRTC voice/video calls, and offline Wi-Fi / Bluetooth Mesh (`com.mnm.plus`). Licensed under **GPL-3.0-only** (`LICENSE`).

## Build from source (F-Droid / FOSS flavor)
The `foss` flavor is 100% free and open-source software with zero Google Play Services / proprietary dependencies:
```bash
./gradlew assembleFossRelease
```
Android Studio: File → Open → this folder → wait for Gradle Sync → Build → Generate Signed App Bundle / APK.

Media: attach photo (up to 10) or video, then only two buttons — Send and Edit. Edit opens crop/text for photos and trim for video.

## 1.19
- New look: animated transitions, rounded dialogs, press animations, gradient avatars/buttons, Telegram-style bubbles (tail on last bubble of a group), smooth vector icons.
- Swipe a message left to reply. Reply to text with a photo/voice/file and to a photo with text; quotes show a thumbnail and jump to the original.
- Mic/send button morphs depending on whether the field has text.
- Last seen: Settings → Privacy → "Show last seen". If off, everybody shows "last seen recently" for you and you for them; if on, exact times both ways.
- Calls: Opus FEC + tuned bitrate, 720p30 video, DSCP, more public STUN servers, friendly connection-quality indicator (tap it for technical details).

## 1.20
- **Contacts** button on the main screen (list of all saved contacts, search, rename, delete contact).
- Deleting a chat only clears the history: the contact stays in Contacts, you can write again. A new message from that person brings the chat back.

## 1.21
- Music removed (player, "Nortix Музика" channel, "My music").
- **Active sessions** moved to Settings → Privacy (Telegram style): this device, "Terminate all other sessions", new logins to approve or reject, tap a session to end it.

## 1.24
- **Video calls fixed.** The video offer was bigger than the ~4 KB limit of the signalling servers (ntfy), so it never arrived while the tiny "hang up" did. Big call SDPs are now compressed and sent in small encrypted pieces, and reassembled on the other side.
- **Both dial each other at the same time:** the call connects by itself (lower ID stays the caller, the other phone answers without ringing) instead of both ringing forever.
- Voice -> video upgrade works from either side (the other phone switches to the video screen and asks for the camera). One shared EGL context for camera + renderers (no black picture after an upgrade).

## Security fixes (MobSF report)
- PBKDF2 now always uses HMAC-SHA256 (new `Kdf.java`); the SHA-1 fallback for Android 7.x is gone. This also makes backup files portable between old and new phones.
- Removed `Log.e` that wrote call audio errors to logcat.
- New `LanMesh.java`: phones on the same Wi-Fi / Ethernet / hotspot find each other (UDP beacons on port 8990) and link over TCP (port 8989) without any internet. Uses the same Mesh toggle in settings.

## 1.25 — central server
- Login: phone number (Firebase SMS) + password + e-mail code (2FA). Server: `nortix-server/` (Go, FreeBSD). One persistent TLS/TCP connection per phone (Conn.java), server certificate pinned.
- ntfy, Tor and the public relay list are no longer used for messages. LAN mesh (LanMesh / Bluetooth) still works offline.
- New phone: log in -> identity, contacts and chats are restored from the backup that is encrypted with your password.
- Find people by phone number (Find -> "Find by phone number"); only SHA-256 hashes of numbers are sent.


## 2.2.6
- Pure FOSS product flavor (`foss`) with zero Google Play Services / Firebase dependencies (`assembleFossRelease`).
- Email OTP + password authentication (no Firebase SMS) with encrypted key backup & multi-device sync.
- Message pinning across personal chats, Secret Chats, groups, channels, and Saved Messages.
- New-device login security banner (device + GeoIP city/country) with active session management (`Settings -> Privacy -> Active sessions`).
