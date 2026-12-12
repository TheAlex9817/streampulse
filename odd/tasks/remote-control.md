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
  target, required on every request and compared in constant time.
- The server binds to the LAN address only while the toggle is on, like the phone editor.
- No pairing database, no cloud, nothing leaves the network.
- A wrong PIN is rate-limited per address (five tries, then a one-minute pause), so four
  digits are not brute-forceable from a laptop in the same Wi-Fi.

### Failure modes, decided in advance

| Situation | Behaviour |
|---|---|
| Target unreachable | The controller shows "no responde" and keeps the device in the list; retry on demand |
| Target asleep | The command wakes it: the player activity is started with the screen-on flags |
| Two controllers | Last command wins; each controller sees the state it caused on the next poll |
| Different playlists | Play by URL; the target uses its own row when it recognises the URL |
| Multicast blocked by the router | v2: manual `ip:port` + PIN entry |
| PIN wrong | 401 with the remaining attempts; the controller asks again |
| Feature off | No server, no advertisement; the device disappears from the list |

## Slices

1. **Protocol core** (this slice): models, server, client, PIN, rate limit, socket tests.
2. **Discovery**: NSD advertiser and browser, with the service record.
3. **App wiring**: Settings toggle, a Remote screen (list + controls + channel picker),
   and the target side turning a command into playback.
4. **Device pass**: Shield + phone on the same LAN, real commands, wake from sleep.
