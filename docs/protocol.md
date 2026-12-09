# Wire protocol v1

All integers are big-endian. The Android app and the Windows server must both pass the byte fixtures in `protocol/vectors.json`.

## Ports

| Port | Transport | Use |
|------|-----------|-----|
| 47800 | TCP + TLS (1.2 or 1.3) | control channel: pairing, clicks, keys, text, media, heartbeat. Windows 10 only offers TLS 1.2; the pinned certificate is what authenticates the PC. |
| 47801 | UDP | encrypted pointer motion and scroll |

mDNS service type: `_pcremote._tcp`, TXT records `v=1`, `name=<pc name>`, `fp=<first 16 hex of cert SHA-256>`.

## TCP frame

```
[u16 length][u8 type][payload ...]      length = 1 + payload size, max 16384
```

| Type | Name | Direction | Payload |
|------|------|-----------|---------|
| 0x01 | HELLO | phone to PC | `u8 version`, `16 bytes device id`, `u8 nameLen`, `name (UTF-8)`, `u8 tokenLen`, `token` |
| 0x02 | BUTTON | phone to PC | `u8 button` (1 L, 2 R, 3 M, 4 X1, 5 X2), `u8 down` (1 down, 0 up) |
| 0x03 | KEY | phone to PC | `u16 code`, `u8 flags` (bit0 extended, bit1 up, bit2 virtual). By default `code` is a hardware scan code (modifiers, arrows, function keys). With bit2 it is a Windows virtual-key code, which follows the PC's keyboard layout; use it for letter shortcuts so Ctrl+Z is Z on QWERTY, QWERTZ and AZERTY alike. |
| 0x04 | TEXT | phone to PC | UTF-8 string, sent as Unicode input |
| 0x05 | MEDIA | phone to PC | `u8 code` (1 play/pause, 2 next, 3 prev, 4 vol up, 5 vol down, 6 mute, 7 stop) |
| 0x06 | COMBO | phone to PC | `u8 count` (1 to 8), then `count` x (`u16 code`, `u8 flags`, same as KEY); pressed in order, released in reverse |
| 0x07 | PING | both | `u64 timestamp` (opaque, echoed back) |
| 0x08 | RELEASE_ALL | phone to PC | empty |
| 0x09 | SESSION_KEY | PC to phone | `u32 sessionId`, `32 bytes AES-256 key` |
| 0x0A | MOVE_SCROLL | phone to PC | `u8 kind` (1 move, 2 scroll), `i16 dx`, `i16 dy`; used instead of UDP when UDP does not get through |
| 0x0F | UDP_OK | PC to phone | empty; the PC sends it when a valid UDP probe arrived |
| 0x0B | PONG | both | `u64 timestamp` copied from PING |
| 0x0C | PAIR_REQUEST | phone to PC | `u8 version`, `16 bytes device id`, `u8 nameLen`, `name`, `16 bytes client nonce`, `u8 oneTimeTokenLen`, `oneTimeToken` (empty when pairing by code) |
| 0x0D | PAIR_RESULT | PC to phone | `u8 accepted`, then if accepted: `u8 tokenLen`, `device token` |
| 0x0E | ERROR | PC to phone | `u8 code`, UTF-8 message |

The server accepts only HELLO or PAIR_REQUEST until the connection is authenticated. Anything else closes the connection.

Server behaviour that is part of the protocol:

* If nothing arrives from the phone for 3 seconds, the server runs RELEASE_ALL itself.
* Closing the TCP connection also runs RELEASE_ALL.

## Pairing

1. The PC creates a self-signed certificate once and keeps it. Its SHA-256 fingerprint `fp` identifies the PC.
2. QR path: the PC shows `pcremote://<ip>:47800?fp=<64 hex>&t=<one-time token, 22 chars base64url>`. The phone connects over TLS, requires the certificate to match `fp`, and sends PAIR_REQUEST with the one-time token. The PC accepts without a prompt and invalidates the token.
3. Code path: the phone connects over TLS (trust on first use) and sends PAIR_REQUEST with an empty token. Both sides show a 6-digit code: first 3 bytes of `SHA-256(certDer || clientNonce)` as a number mod 1,000,000, zero padded. The user clicks Allow on the PC.
4. On accept the PC sends PAIR_RESULT with a random 32-byte device token, then SESSION_KEY; the connection is now authenticated and the phone can start sending input. The PC stores only `SHA-256(token)`. The phone stores `fp` and the token in the Android Keystore. On refusal the PC sends PAIR_RESULT with `accepted = 0` and closes (plus ERROR 3 when pairing is not open).
   Pairing only works while the "Add a phone" window is open on the PC (5 minutes at most), and only one approval prompt can be pending at a time.
5. Later connections: TLS with the pinned certificate, then HELLO with the token. On success the PC sends SESSION_KEY.

## UDP datagram

```
[u32 sessionId][u64 counter][ciphertext 5 bytes][tag 16 bytes]     33 bytes total
```

* Cipher: AES-256-GCM with the key from SESSION_KEY.
* Nonce (12 bytes): `sessionId (4) || counter (8)`.
* Associated data: the first 12 bytes (`sessionId || counter`).
* Plaintext (5 bytes): `u8 kind` (1 move, 2 scroll), `i16 dx`, `i16 dy`.
* Move deltas are in 1/16 pixel. Scroll deltas are in wheel units (120 = one notch).
* The counter starts at 1 and must increase for each datagram. The server drops any datagram whose counter is not greater than the highest it has accepted for that session. Bad tags are dropped silently, with no reply.
* The phone sums deltas per frame and sends at most 120 datagrams per second.

## Discovery (mDNS, optional)

The PC announces `_pcremote._tcp` on the local network (Windows: `DnsServiceRegister`; Android: `NsdManager`). The instance name is `RemoteControlForPc-<PC name>`, the port is the TCP port, and the TXT records are:

| key  | value |
|------|-------|
| `v`    | `1`, the discovery format version; clients ignore other values |
| `name` | PC name for display |
| `fp`   | first 16 hex characters of the certificate's SHA-256 fingerprint |

Discovery is a convenience only and is not trusted: the phone matches a saved PC by `fp` to update its address, but every connection is still authenticated by the full pinned fingerprint, and pairing a PC that was only discovered still needs the 6-digit code confirmed on the PC.

## UDP fallback

Some networks drop UDP. After SESSION_KEY the phone sends UDP datagrams of kind 3 (probe, dx and dy zero) every 300 ms. A valid probe is answered with UDP_OK on the TCP connection, and the phone then sends motion over UDP. If no UDP_OK arrives within 2 seconds the phone sends motion as MOVE_SCROLL frames over TCP and keeps probing every 3 seconds, switching to UDP if a reply ever comes. Both paths feed the same pointer state on the PC, and the watchdog is fed by either. Older phones ignore UDP_OK, and the server treats probes like any datagram that fails authentication: no reply unless the packet is valid.
