# T-091: Mom's phone with a one-device-at-a-time handoff to the TV

Status: **BUILT on `work/phone-handoff`, not device tested.** Plan approved by the maintainer on 2026-12-11 ("Build it").
Branch: `work/phone-handoff` (from `work/apple-home` at 6e98c88).

## 1. Goal

One provider login (Stalker portal, one box profile) used on two screens in the same home, **never at the same time**:
the Fire TV Stick 4K Max and one Samsung Galaxy S25 Ultra (the maintainer's mother). The provider's rule is "no two
devices at once"; this design keeps to it by making sure only the device that holds the "key" ever contacts the portal.

What the maintainer decided:
- One phone only (Mom's).
- While the phone holds the key, the TV app is fully locked: a full-screen card "Playing on Mom's phone" with one button
  **Watch on TV**. The phone shows **Watch on phone** when the TV holds the key.
- The locked device sends nothing to the portal: no playback, no list download, no category refresh, no episode list,
  no portal logos.
- Switching is strictly stop first, then start, with a short gap.
- Home Wi-Fi only for now. Fire TV on the router's 6 GHz band and the phone on 5 GHz of the same router.

## 2. Install and updates

- **Same app, same APK** (`com.ipvio.stream`). It already installs and runs on phones (`MobilePrefs.isMobile`, touch,
  landscape). One app means one update flow: the in-app update prompt reaches the phone too. No second build to keep.
- First install on the S25 Ultra: open the latest release's `IPVIO-Stream.apk` link in the phone's browser and allow
  that browser to install apps when Android asks (the maintainer does this step on the phone).

## 3. Pairing (once)

1. TV: Settings > **Mom's phone** > **Pair a phone**. The TV shows a QR code and a 6-digit code, valid 5 minutes.
2. The QR holds only the TV's local address and a one-time pairing secret. No login details.
3. Phone: scan the QR with the Samsung camera. It opens the app through a link (`ipvio://pair?...`, new intent filter in
   the manifest). No scanning library is added. Fallback: type the TV address and code shown under the QR.
4. Phone and TV prove they both know the pairing secret, then agree on a long shared key (stored with `Secrets`, which
   uses the Android keystore). The pairing secret is then thrown away.
5. Over Wi-Fi, encrypted with that key (AES-GCM), the TV sends:
   - the Stalker login exactly as stored (`StalkerLogic.Source.encode()`: portal, MAC, serial, device IDs, box model),
   - the TV's cached lists (`pl_*.m3u.gz` and the binary cache), so the phone **never downloads the lists from the portal**.
6. The pairing page tests the connection both ways (TV to phone and phone to TV). If the router blocks it, the page
   says so in plain words (see section 8).

The phone gets nothing else from the TV (no Trakt, keys, favourites) unless asked later.

## 4. The key

State on each device, saved in prefs `ipvio_handoff` (new file, no existing key touched):
`holder` (TV or PHONE), `gen` (a number that goes up by one on every handover), `peer` (address), `pairedAt`.

The device with the higher `gen` wins any disagreement.

### Watch on phone (phone holds nothing, TV app reachable)
1. Phone sends **take** (signed, see section 6).
2. TV stops the player, cancels list and category jobs, forgets its portal session (`StalkerApi` sessions map), saves
   `holder=PHONE, gen+1`, shows the lock card, answers OK.
3. Phone waits 3 seconds, saves the same state, then logs in and plays.

### Watch on TV (TV is locked)
1. TV sends **release** to the phone.
2. Phone stops, forgets its session, saves `holder=TV, gen+1`, answers OK. The TV waits 3 seconds and unlocks.
3. Phone not answering (app closed, phone off, out of the house): the TV tries for 10 seconds, then takes the key. The
   phone only streams while its app is open and on screen (section 5), so a phone that does not answer is not streaming.

### TV app is off (Fire TV asleep or the app closed)
- The phone shows "The TV app is off" and still offers **Watch on phone**. It takes the key (`gen+1`) without the TV.
- When the TV app starts, **before any portal request**, it asks the phone. Phone holds a higher `gen`: the TV shows
  the lock card. Phone does not answer within 4 seconds: the TV takes the key back (`gen+1`).
- While streaming, the phone checks the TV every 20 seconds. The moment the TV shows a higher `gen`, the phone stops.

## 5. Gate: where the locked device is stopped

One check, `HandoffGate.mayUsePortal()`, in the few places all portal traffic passes:
- `StalkerApi.call()`: the single place every portal request is sent (login, lists, categories, episodes, play
  address, search, EPG probe). When locked it sends nothing; `login()` reports "Playing on Mom's phone".
- Coil image loader (`DevicePerf.imageLoader`): requests to the portal's host are refused while locked (logos).
- Start-up and timed list refresh (`PlaylistStore`): skipped while locked.
- Player: a lock event closes the player at once.

On the phone in handoff mode:
- Leaving the app or turning the screen off stops playback and forgets the portal session after 30 seconds.
- All app traffic is bound to the Wi-Fi network (`ConnectivityManager.bindProcessToNetwork`), so Samsung's
  "switch to mobile data" can never send a request from another internet address.
- Plays only on the home Wi-Fi: the network name saved at pairing must match. Reading the Wi-Fi name needs the location
  permission on Android; the phone asks once during pairing. If the name cannot be read, the router address saved at
  pairing is used instead.
- The phone does not show "Refresh lists"; new lists come from the TV over Wi-Fi when the TV refreshed them.

## 6. Network and security

- New small server `HandoffServer` on both devices (ports 8790 to 8795), only while paired. Separate from the phone-remote
  server, so `/r`, `/b/CODE` and the 4-digit code stay as they are.
- Every message is signed with the shared key (HMAC-SHA256) and carries a time and a one-time number, so another device
  on the Wi-Fi cannot control the TV or replay an old message. Login details only travel encrypted.
- The phone finds the TV at its saved address; if the address changed, it looks it up on the home network (Android's
  built-in network service discovery, no new library). If both fail: "Can't find the TV", with Pair again.
- Unpair on either device deletes the shared key; unpair on the phone also deletes the copied login and lists.

## 7. Phone layout (S25 Ultra)

Phase 1 (this task), tuned for the phone, Apple look like the TV:
- Full screen, landscape (as today), drawn around the camera hole and the gesture bar, 120 Hz.
- Simple home for Mom: Watch on phone / Watch on TV bar on top, then Movies, Series, Live TV, Search, History.
- Touch: bigger tap targets, swipe rows, tap a poster to open, player with tap to show controls, double-tap to skip.
- Hardware decoding stays on (the phone handles the same streams as the TV).

A portrait layout is not in this task; it can follow if wanted.

## 8. Wi-Fi bands and router isolation

6 GHz and 5 GHz of the same router are one home network: the devices get addresses in the same range and can reach each
other. This only fails when the router has "client isolation" / "AP isolation" switched on for one band or a guest
network. The pairing test (section 3, step 6) detects that and tells the maintainer to switch isolation off for the
main network. The public internet address is the same for both bands, so the portal sees the same address either way.

## 9. Affected files

New: `HandoffLogic.kt` (key state, gen rules, message signing, pure Kotlin), `HandoffGate.kt`, `HandoffServer.kt`,
`HandoffUi.kt` (pairing card, lock card, Watch on phone/TV bar), `PhoneHome.kt` (phone home), tests
`HandoffLogicTest.kt`.
Changed: `StalkerApi.kt` (gate in `call`, forget sessions), `DevicePerf.kt` (image gate), `PlaylistStore.kt` (skip
refresh when locked, accept lists from the TV), `PlayerScreen.kt` (close on lock), `MainActivity.kt` (start/stop the
handoff server, phone stop on leaving the app, pairing link), `AndroidManifest.xml` (intent filter for `ipvio://pair`,
location permission), `AppleSettings.kt` (Mom's phone section), docs (`PHONE.md`, `SECURITY.md`, `CHANGELOG.md`,
`BEHAVIOUR-REGISTER.md` B-053 to B-056), `WORK_STATE.md`.
No new dependencies. No storage format change (new prefs file only).

## 10. Tests

- JVM tests: gen rules (higher gen wins, stop before start, timeouts), message signing and replay refusal, pairing
  code expiry, home-network check logic.
- CI build on `work/phone-handoff`. Nothing ships to `main` (and the TV) until the build is green.
- Device tests for the maintainer (cannot be run here): pairing, both handovers, TV off case, phone leaves the house,
  phone on mobile data, router isolation message.

## 11. Risks

- Not tested on a real phone or TV before the maintainer installs it.
- If the phone streams with the TV app off and the Wi-Fi drops between them at the exact moment the TV app starts, the
  TV could start too. The TV only waits 4 seconds for the phone. Accepted; noted for the device test.
- Portal sessions are forgotten, not logged out (Stalker portals have no reliable log-out call); the next login from
  the other device replaces the token, the same as when a box restarts.

## 12. As built (differences from the plan)

- Files: `HandoffLogic.kt` (pure Kotlin: key state, winner, links, signing, AES-GCM, list file rules), `Handoff.kt`
  (state, gate, messages, pairing, list copy, resume), `HandoffNet.kt` (client, `HandoffServer`, pairing web page),
  `HandoffUi.kt` (lock card, home Wi-Fi card, pairing card), section "Mom's phone" in `AppleSettings.kt`. The planned
  `HandoffGate.kt`, `HandoffServer.kt` and `PhoneHome.kt` are part of those files; `PlayerScreen.kt` is unchanged (the
  player is closed from `MainActivity`).
- Home Wi-Fi: no location permission. The phone stores a fingerprint of the home network at pairing (router address of
  the default route plus the IPv4 network range) and compares it on every Wi-Fi change.
- Pairing has no 6-digit code: the QR code only. The pairing web page on the TV has "Open IPVIO Stream" and a download
  button. If the phone cannot reach the TV, the phone names guest networks and AP/client isolation.
- Stop not confirmed: when the other device does not answer, the first press of Watch on TV / Watch on phone explains and
  starts nothing; a second press within 30 seconds starts. This replaces the automatic take-over after 10 seconds.
- A TV that starts with no answer from the phone takes the key back (with a higher number than the phone's), so a phone
  that took the key alone always stops when it next talks to the TV.
- Resume: the device that stops sends the title, season, episode and the saved position with its answer; the device that
  starts opens that title at that position (`Handoff.Play`, `MainActivity`).
- The phone copies the TV's language filter (so the TV's stored list fits) and the TV's `http.agent` (player user agent).
- The phone stops and forgets its session as soon as the app goes to the background (no 30-second delay).
- Phone layout: the existing app screens (Apple look) on the phone in landscape, now full screen with the system bars
  hidden. A separate phone home was not built.
- No background service on the TV: Watch on TV is pressed on the TV, so the TV app is running when it matters. If the
  Fire TV closed the app, the phone gets no answer and needs the second press.

Checks: JVM `HandoffLogicTest` 9/9 (local Kotlin compiler, JUnit 4.13.2); `Handoff.kt`, `HandoffNet.kt` and
`HandoffLogic.kt` compile against `android.jar` with stubs for the other app classes; Compose files only by CI.
Behaviour register B-053 to B-055. Not device tested.

### Fix after the first device try (1.5.3-havi.26)

Pairing on the S25 Ultra failed with "Can't reach the TV" on the same Wi-Fi while the phone's browser could open the
TV's pairing page. The app targets API 37; Android 17 blocks local network connections of such apps until
`ACCESS_LOCAL_NETWORK` ("Nearby devices", runtime, NEARBY_DEVICES group) is granted, and blocked TCP connects time out.
The phone now asks for it before pairing and shows "Allow Nearby devices" if it is turned off later. The Fire TV (Fire
OS, older Android) is not affected.

