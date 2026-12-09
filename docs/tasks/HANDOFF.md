# Handoff: tvOS-style redesign of this fork

Written 2026-12-08 to move the work from a long chat session to a new Claude Code session. Read `CLAUDE.md` first, then this file, then the newest entries at the top and bottom of `docs/tasks/WORK_STATE.md`. Do not repeat analyses recorded here.

## 1. The fork and how it is used

- Repository: `HaviPatel/iptv-stbemu-alternative` (fork of IPVIO Stream). Working branch: `work/apple-home`. `main` = what is installed on the TV.
- Device: Fire TV Stick 4K Max. Login is a Stalker/Ministra portal (MAC address, device ID, signature). Credentials live only in the app on the device, never in the repository or in reports.
- Purpose: replaces STBEmu Pro, mainly for older family members. Every screen must be minimal, obvious with a D-pad, fast, and light on storage.
- Updates reach the TV over the air: the in-app updater reads `update.json` from the latest GitHub release.

## 2. How work ships in this fork (the practice so far)

The assistant cannot run Gradle. The loop has been:

1. Commit on `work/apple-home` (English, with the attribution trailers) and push.
2. `.github/workflows/ci-check.yml` builds `work/**` branches (compile + unit tests) and uploads the log to the pre-release `ci-log` as `build-work-apple-home.log`. The first line holds the commit hash and the result. Poll it:
   ```bash
   H=$(git rev-parse HEAD)
   for i in $(seq 1 57); do
     curl -sSL --max-time 15 "https://github.com/HaviPatel/iptv-stbemu-alternative/releases/download/ci-log/build-work-apple-home.log?t=$i$RANDOM" -o /tmp/ci.log
     head -1 /tmp/ci.log | grep -q "$H" && break; sleep 10
   done
   head -1 /tmp/ci.log; grep -E '^e: |BUILD|FAILED|What went wrong' /tmp/ci.log | head -30
   ```
   A failure that is only a network error while fetching dependencies is fixed by re-running the job (`gh run rerun <id>`).
3. When the build is green: fast-forward `main` to the work branch and push. `.github/workflows/publish-apk.yml` builds the signed APK and publishes a release with `update.json` (`versionCode` = run number × 100, `versionName` = `1.5.3-havi.<run>`; last published: 2300 = 1.5.3-havi.23). Check it:
   ```bash
   curl -sSL "https://github.com/HaviPatel/iptv-stbemu-alternative/releases/latest/download/update.json"
   ```
4. **Every push to `main` publishes an update to the TV.** Do not push docs-only commits to `main`; leave them on the work branch until the next app change.
5. `release.yml` is switched off in this copy. This differs from the `dev`/pull-request flow in `CLAUDE.md` section 16; the maintainer wants changes on the TV quickly. Ask before changing the flow.

Per change, as `CLAUDE.md` requires: a JVM test where the logic allows (`*Logic.kt`, `app/src/test/java/com/ipvio/stream/`), a behaviour register entry (next free ID: **B-050**), `.claude/scripts/behaviour-check.sh` (86 markers, 0 missing on 2026-12-09), a line under `## Unreleased` in `CHANGELOG.md`, and a `WORK_STATE.md` entry. Nothing here is device tested unless the maintainer says so.

## 3. Working with the maintainer

- Plain, casual language, no jargon. Short answers on a phone screen. Say what changed, what to try on the TV, and what is not done.
- Uses Claude only through the Claude app (Windows, Android); does not use a terminal. ADB on the Fire TV is possible: the maintainer can run commands you give and send back the output files (`adb connect <ip>:5555`, `adb logcat -c`, `adb logcat -d -v time > ipvio-log.txt`, `adb shell dumpsys meminfo com.ipvio.stream`, `adb exec-out screencap -p > screen.png`).
- Keep it minimal. Do not add features nobody asked for. When asked only to explain something, explain and do not change code.
- Posters, not scene stills, in Continue watching and the rows.
- Never ask for or accept GitHub passwords or tokens. The signing key and secrets stay in GitHub secrets.
- Feature removal: a list of removable features was offered; the maintainer never picked any, so nothing was removed. Ask before removing anything (section 6 of `CLAUDE.md`).

## 4. The redesign: what exists

Two looks, switched in Settings ("Apple-style home", default on; off = classic screens). The Apple look was first built from an Apple TV app style HTML prototype (B-031 to B-043), then moved to the **tvOS** look (Apple TV system, not the TV app) from the design prototype in `docs/design/tvos-prototype/` (B-044 to B-048).

Design prototype: `docs/design/tvos-prototype/*.dc.html` (one board per screen: Main, Profiles, Control, Browse, Detail, Series, Player, Live, Search, Settings, plus the `Poster` component and `canvas.json`). Sizes are in pixels of a 1920×1080 screen; in Kotlin use `ax(px)` for sizes and `axs(px)` for text.

| Screen | Files | Register |
|---|---|---|
| Home: Top Shelf per focused tile, glass dock (For You, Movies, Series, Live TV, Search), tile rows incl. Refresh lists and Settings; For You = recommendation rows | `TvHome.kt`, `HomeScreen.kt` (`tvHome`, `forYou`) | B-044, B-041 |
| Refresh lists (top bar, home tile, Control Center): downloads the lists again, banner with result | `ListRefresh.kt`, `RefreshLogic.kt` (+ test), `PlaylistStore.refreshNow` | B-045 |
| Movies / Series pages, glass tab bar that fades on scroll, card focus = lift + shine | `HomeScreen.kt` (`tab in 1..2 && apple`), `AppleUi.kt` (`AppleHome`, `AppleTopBar`), `TvLook.kt` | B-046 |
| Control Center (menu key or profile circle): profiles, refresh, sleep timer, subtitles, movie language, kids lock, search, settings | `TvControl.kt` | B-047 |
| Search: one row of keys, 123/ABC, Space, Delete, Say it | `AppleSearch.kt` | B-048, B-036 |
| Movie page: language copies, trailer, cast, more like this | `AppleDetail.kt` | B-031, B-043 |
| Series page: season by season loading for Stalker | `AppleSeries.kt`, `LazySeries.kt`, `StalkerApi.kt` (`seasonPlan`, `seasonStep`) | B-032, B-042 |
| Player controls (movies, episodes) | `ApplePlayer.kt`, `PlayerScreen.kt` (`appleVod`) | B-033 |
| Live TV: category chips, preview with the selected show, guide grid with now line and reminders (tvOS layout, 2026-12-09); TV guide colours | `AppleLive.kt`, `LiveTab.kt`, `LiveGridLogic.kt` (+ test), `PlayerGuide.kt` | B-034, B-049, B-035 |
| Settings (six sections, classic settings behind "Advanced") | `AppleSettings.kt` | B-037 |
| Categories grid, profile picker, person page | `CategoriesScreen.kt`, `AppleUi.kt`, `CastUi.kt`, `PersonFilmoLogic.kt` | B-038, B-039, B-040 |
| Own recommendations, language copies of one title | `Reco.kt`, `RecoLogic.kt`, `LangVersionsLogic.kt` (+ tests) | B-043 |

Notes:
- Apple-look texts are English only (`Text(raw = true, …)`), not in the dictionaries yet.
- Fonts: Inter, Bebas Neue (big titles), Playfair Display (no longer used since B-046; can be removed to save space, ask first). Licences in `licenses/`.
- Coil disk cache is limited to 120 MB (`DevicePerf.kt`).

## 5. Open items

Next design steps:
1. ~~Live TV in the prototype layout~~: done 2026-12-09 (B-034, B-049), not device tested. The grid needs programme info to be useful (see "what's on now" below).
2. **Player** (`Player.dc.html`): info panel, glass timeline with scrub thumbnail, subtitles/audio/sound menus, "Ends at".
3. A device pass with the maintainer over B-031 to B-049.

Waiting on the maintainer:
- **Live TV "what's on now"**: the provider sends no programme guide; the portal EPG is not read yet (only a "Stalker EPG probe" line goes to the Diagnostics log). Plan: portal `get_short_epg`, then a public XMLTV source (epgshare01), then the preview. Needs that log line or a go-ahead.
- **Duplicate titles** in categories and search (for example in Hindi Dubbed 4K): the provider has several entries with different play addresses, and entry IDs are hashes of those addresses. Search merges only exact name + year + language. Offered: merge with the looser `LangVersionsLogic.titleKey`. No answer yet. Do not change it unasked.
- **Storage**: APK about 23 MB. Dropping the emulator ABIs (x86, x86_64, about 8 MB) and the WireGuard VPN library (largest part) needs approval (Gradle change, feature removal).
- **TMDB key** for posters and cast: asked for, not provided yet. Never commit one.
