# Remote control: control what the other devices play

Status: **slice 1 done** (protocol core). Slices 2-4 pending.

## The problem

The user watches on a Shield, and has phones and tablets on the same LAN. Walking to the
TV to change the channel, or asking someone to do it, is the friction. They want any of
their devices to pick what another one plays and to drive its playback.

## Design

Every install is both a **target** (can be controlled) and a **controller** (can control).
No account, no cloud, no central server: if the devices are on the same network, they see
each other.

### Roles and discovery

- Each device that turns on *Remote control* in Settings starts a small HTTP server on the
  LAN and advertises `_streampulse._tcp` through Android's NSD (`NsdManager`).
- The TXT record carries `name` (what the user sees), `version` and `pin=required`. It
  never carries the PIN.
- A controller browses the same service type, lists the peers with their name and last
  state, and talks HTTP to the one the user picks.

### Protocol (v1)

HTTP/1.1 on the LAN, JSON bodies, ephemeral port.

| Request | Answer |
|---------|--------|
| `GET /state` | `{"device":"Salón","title":"LaLiga","playing":true,"positionMs":12000,"kind":"LIVE"}` |
| `POST /command` `{"action":"play","url":"...","name":"...","kind":"LIVE"}` | `{"ok":true}` |
| `POST /command` `{"action":"pause"}` / `resume` / `stop` / `next` / `previous` | `{"ok":true}` |
| `POST /command` `{"action":"seek","positionMs":120000}` | `{"ok":true}` |

Every request carries `X-Remote-Pin`. Missing or wrong → `401`. Malformed JSON → `400`.

### Why play by URL, not by id

Stream ids are per-device rows. The controller that has the same playlist could send the
id, but a phone with a different playlist, or a TV that imported the list a week later,
would point at the wrong row. The command carries `url`, `name` and `kind`; the target
plays that URL even if it is not in its catalogue, and enriches it with its own row when
the URL matches one.

### Security

- The PIN is the secret: four digits, generated when the feature is enabled, shown on the
  target, required on every request and compared in constant time. **New PIN** in Settings
  replaces it and restarts the server: shown to a guest once, it stops being a secret.
- The server binds to the LAN address only while the toggle is on, like the phone editor.
- No pairing database, no cloud, nothing leaves the network.
- A wrong PIN is rate-limited per address (five tries, then a one-minute pause), so four
  digits are not brute-forceable from a laptop in the same Wi-Fi.

### Failure modes, decided in advance

| Situation | Behaviour |
|---|---|
| Target unreachable | The controller shows "wrong PIN, or the device does not answer" and disconnects; the device stays in the list and can be opened again |
| Target playing while the app is in the background | Answers: the server lives with the process, and a command starts the player activity, which wakes the screen |
| Target with the app killed or the phone in Doze | No answer. The process owns the server, so a phone that sleeps deeply stops listening; a TV on mains power does not. A foreground service would close this, at the cost of a permanent notification (not in this version) |
| Two controllers | Last command wins; each controller sees the state it caused on the next poll |
| Different playlists | Play by URL; the target resolves it against its own rows and refuses a URL it does not have, instead of playing blind |
| Multicast blocked by the router | v2: manual `ip:port` + PIN entry |
| PIN wrong | 401; after five wrong tries from one address, 429 until a minute passes (the right PIN waits too) |
| Feature off | No server, no advertisement; the device disappears from the list |

### Identity on the network

The mDNS **instance name is not the device name**. NSD renames an instance that clashes
(`SHIELD (2)`, `SHIELD (3)`), and since the advertisement restarts on every enable, PIN
change or app update, each restart used to invent a new ghost in the list. The instance
name now ends with a short per-install id (`SHIELD-3f2a91cc`), and the record carries:

| TXT | Purpose |
|---|---|
| `version` | protocol version |
| `pin=required` | a PIN is needed; the PIN itself never travels |
| `id` | stable per install; peers deduplicate by it |
| `name` | what a person reads |

A peer from an older build has no `id`/`name`: it falls back to the instance name, which
is why the readable name is the first part of it.

## Slices

1. **Protocol core** — done (#15): models, server, client, PIN, rate limit, socket tests.
2. **Discovery** — done (#16): NSD advertiser and browser, service record with
   `version=1` and `pin=required` (never the PIN).
3. **Settings** — done (#17): the toggle and the PIN, both device-local and out of backups.
4. **App wiring** — done (#20), on top of two fixes found on the device:
   the target must not crash the process (#18) and the playback handle must be detached
   when the player closes (#19). Settings toggle, Remote screen (devices, PIN, state,
   previous/pause/resume/next/stop, send what I'm watching), target turning a command
   into playback.
5. **Device pass** — partially done, on the Shield alone:
   - mDNS advertises the device; the Remote screen lists it and connects with the PIN.
   - `/state` 401 without the PIN; pause, resume and next reach the real player; a remote
     `play` changes the channel; the rate limit answers 429 for a minute and then 200.
   - Closing the player reports an empty title and `playing:false`, and commands answer
     `ok:false` instead of a fake success.
   - **Pending**: two physical devices (phone as controller), and the phone-as-target
     Doze case described above.
