# Behaviour register

This file lists user-visible behaviours that must not disappear when code changes. It is the record the maintainer asked for after a
Left-key regression (25 Nov 2026): a change to one screen silently broke a behaviour that had worked before.

## Rules

1. **Every new feature or changed behaviour gets an entry** here, in the same change. Entry = expected behaviour, the code marker that
   must stay in the code, and the manual test steps for the device.
2. **Every change to code that has an entry is checked against it.** Run `.claude/scripts/behaviour-check.sh` (read only). It fails when a
   marker is no longer in its file. Then go through the test steps of the touched entries before the change is reported as done.
3. **Removing a behaviour** needs the maintainer's approval (CLAUDE.md section 6). Remove its entry in the same change, and say so in the CHANGELOG.
4. The markers are a tripwire, not a proof. They show that the code is still there; only the device test shows that it works.
   Mark entries that have no device test yet as **not device tested**.

## Entries

Format used by `behaviour-check.sh`: one line `- Marker: \`text\` in \`path\`` per marker. The path is relative to the repository root.

### B-001 Movies and Series, list view: Left from the grid returns to the same category

- Expected: in a category (e.g. "Romance") press Down into the titles grid, then Left in the first column. Focus goes back to the
  category "Romance", not to a neighbour such as "Mystery". Fixed in 25 Nov 2026 with an explicit handler (the spatial focus
  search picked the row at the same height).
- Marker: `fun backToCategory()` in `app/src/main/java/com/ipvio/stream/CategoriesScreen.kt`
- Marker: `ev.key == Key.DirectionLeft && i % cols == 0` in `app/src/main/java/com/ipvio/stream/CategoriesScreen.kt`
- Expected (28 Nov 2026): going back from the grid to the category list does not move the list when the category is on screen (no jump).
- Test steps: Movies > Categories (list view). Move to "Romance", Down into the grid, Left. Expect "Romance", and the category list stays still. Repeat with Series, with a category that is not first, and after moving Down through the list so the category is in the middle.
- Status: fixed 25 Nov 2026, not device tested.

### B-002 Movies and Series: the selected category is remembered by name

- Expected: leaving a list and coming back restores the category that was selected, also after the list was rebuilt (#65).
- Marker: `CatMemory.selName` in `app/src/main/java/com/ipvio/stream/CategoriesScreen.kt`
- Test steps: select a category other than the first, open a title, go back. The same category is selected and the focus is in it.

### B-003 Live TV: Left from the grid returns to the same category

- Expected: same as B-001 for Live TV. Works since 1.4.x; checked on 25 Nov 2026.
- Expected (wrap, 25 Nov 2026): Up on the first category ("Playlist" or "Home") goes to the last category; Down on the last goes to the first. Same as the channel list and TV guide.
- Marker: `backToCategory()` in `app/src/main/java/com/ipvio/stream/LiveTab.kt`
- Marker: `GuideWrapLogic.wrapTarget(catFocusIdx, names.size` in `app/src/main/java/com/ipvio/stream/LiveTab.kt`
- Marker: `onFocus = { catFocusIdx = i }, onRight` in `app/src/main/java/com/ipvio/stream/LiveTab.kt`
- Test steps: Live TV, category "Sport", Down, Left. Expect "Sport". Wrap: on the first category press Up, expect the last one; on the last press Down, expect the first. Not device tested.

### B-004 Search: picking a recent search keeps the focus in the search screen

- Expected: pick a recent search chip; focus stays on the search screen, not in the sidebar (#101).
- Marker: `Same as #101 above` in `app/src/main/java/com/ipvio/stream/SearchScreen.kt`
- Test steps: Search, empty field, pick a chip. Focus stays in the search screen.

### B-005 Search: "Show all hits" is reachable on an empty category

- Expected: on a category with no hits, Down from the category tiles goes to "Show all hits"; OK shows all hits.
- Marker: `noHitsBtn` in `app/src/main/java/com/ipvio/stream/SearchScreen.kt`
- Test steps: Search "xyzabc"-type word with hits only in another category; select the empty category; Down; OK.

### B-006 Home: "Top rated" shows each TMDB title once

- Expected: the same film from several provider entries appears once, with its best-rated copy (T-073).
- Marker: `TopRatedLogic.distinctByKey` in `app/src/main/java/com/ipvio/stream/HomeScreen.kt`
- Test steps: Home, "Top rated" row: no title twice (e.g. The Godfather).

### B-007 Lists: the focused row stays in the middle of the screen

- Expected: moving Up/Down keeps the focused row centred until the list ends (T-074). Not on the full detail pages of movies and series: there the page keeps Compose's default scrolling (switched off by `DetailScreen`, 28 Nov 2026).
- Marker: `FocusCenterLogic.scrollDistance` in `app/src/main/java/com/ipvio/stream/MainActivity.kt`
- Marker: `FocusScrollMode.off = true` in `app/src/main/java/com/ipvio/stream/DetailScreen.kt`
- Test steps: any long vertical list; move Down and Up; no row jumps or is cut off. Movie and series detail page: move Up and Down through the buttons and episodes; the picture must not jump.

### B-008 Home and Billboard: the kicker above the title shows only the picture quality

- Expected: FHD, 2K or SD above the title, no "Movie"/"Series" word (25 Nov 2026).
- Marker: `qualityOf(c)?.let { Kicker(it.uppercase()) }` in `app/src/main/java/com/ipvio/stream/HomeScreen.kt`
- Marker: `qualityOf(c)?.let { Kicker(it.uppercase()) }` in `app/src/main/java/com/ipvio/stream/Billboard.kt`
- Test steps: Home hero and Billboard with a title of known quality.

### B-009 Trakt: automatic sync interval setting

- Expected: "Automatically sync" in the Trakt panel with six choices; default every 6 hours; "Only manually" never syncs at app start (T-075).
- Marker: `TraktSyncLogic.autoDue(System.currentTimeMillis(), lastSyncMs(app), autoInterval(app))` in `app/src/main/java/com/ipvio/stream/TraktSync.kt`
- Marker: `TraktSync.setAutoInterval(ctx, ms)` in `app/src/main/java/com/ipvio/stream/ListImportUi.kt`
- Test steps: T-075 in `docs/tasks/T-073-T-074-user-issues-batch.md`.

### B-012 Movies and Category grids: the same film is shown once (T-076)

- Expected: the same film from several provider entries (e.g. "Der Pate" and "The Godfather", both TMDB 238) appears once in a
  category grid and in "Top rated". The provider's TMDB id is used when it is sent; the metadata cache is the fallback.
  Titles without any id stay as they are. Series are not covered yet (see T-076).
- Marker: `TopRatedLogic.collapse(l, { it.tmdb }` in `app/src/main/java/com/ipvio/stream/CategoriesScreen.kt`
- Marker: `TopRatedLogic.keyOf(t.first.tmdb` in `app/src/main/java/com/ipvio/stream/HomeScreen.kt`
- Marker: `(f["tmdb"] ?: f["tmdb_id"])` in `app/src/main/java/com/ipvio/stream/XtreamLogic.kt`
- Marker: `const val VERSION = 7` in `app/src/main/java/com/ipvio/stream/PlaylistCacheIO.kt`
- Test steps: reload the Xtream playlist once (the cache is rewritten in version 7). A category with a film in German and English
  shows it once. Old caches (version 6) still load; the titles are then shown as before until the playlist is reloaded.
- Status: JVM tests of the logic pass (T-076). Not device tested.

### B-013 Search: Up from the number row goes to the recent searches; no kind word on result covers (T-077)

- Expected: pressing Up on the on-screen number row (the keyboard's top row) focuses the first recent search, not the category tiles.
  Result covers under a category heading show no "Movie"/"Series" word (the heading already says it).
- Marker: `onUp: () -> Boolean = { false }` in `app/src/main/java/com/ipvio/stream/SearchScreen.kt`
- Marker: `PosterCard(x, { onOpen(x) }, Modifier.width(sk(168)).restoreFocus(x.id).then(fr), kindBadge = false)` in `app/src/main/java/com/ipvio/stream/SearchScreen.kt`
- Marker: `else if (kindBadge) Badge(kindLabel(item.kind), DS.Scrim)` in `app/src/main/java/com/ipvio/stream/Components.kt`
- Test steps: Search with recent searches; on "1" press Up: the first recent search is focused. Open a category (e.g. Movies) with hits: the covers show no kind word.
- Status: not device tested.

### B-014 Settings: the page moves only when a control is cut off; Down at the last control goes to the Back arrow (T-077)

- Expected: on a settings page the page does not move while the focused control is visible; Down at the last control moves
  the focus to the Back arrow next to the page title (no wrap, no jump of the page, cursor stays visible).
- Expected (28 Nov 2026): holding Down stops at the last control and does not jump on; a new press of Down (after releasing the key) goes to the Back arrow.
- Marker: `if (FocusScrollMode.edgeOnly) FocusCenterLogic.edgeDistance(offset, size, containerSize)` in `app/src/main/java/com/ipvio/stream/MainActivity.kt`
- Marker: `if (!fm.moveFocus(FocusDirection.Down) && !repeat) runCatching { backFocus.requestFocus() }` in `app/src/main/java/com/ipvio/stream/SettingsHub.kt`
- Marker: `val repeat = e.nativeKeyEvent.repeatCount > 0 || now - lastDownAt < 350L` in `app/src/main/java/com/ipvio/stream/SettingsHub.kt` (T-085: remotes without repeat count)
- Test steps: Settings > General: press Down to the last control: the page stops moving before it, the Back arrow gets the focus on the next Down. Hold Down at the end of the list: it stops and does not jump to the top; release and press Down once more: the Back arrow gets the focus. Same on Design > Colors and Sports Hub.
- Status: not device tested. Known limit: the hints under the last control are no longer scrolled into view by Down.

### B-015 Live TV: genre rows (Sport, Movies, Documentaries, Kids, News, Music) can be moved (T-077)

- Expected: a genre row can be moved with Up/Down (floating) or with the menu ("Move up", "Move down", "To the top", "To the bottom").
  The default order is unchanged: genres, favourites, provider categories.
- Marker: `val liveMoveKeys = (liveOrderKeys + groupsAll.keys.toList()).distinct()` in `app/src/main/java/com/ipvio/stream/LiveTab.kt`
- Marker: `val moveCat = plainCat || LiveGenre.isGenreKey(n)` in `app/src/main/java/com/ipvio/stream/LiveTab.kt`
- Test steps: Live TV, on "Sport" press OK and hold or the menu key; move it down two places; restart the app: it keeps the place. The default order is as before.
- Status: not device tested. The switch "Genre categories in Live TV" still turns all of them off.

### B-016 Playlist lists: Left or Right closes them, like Back (T-077)

- Expected: the playlist list opened from the top bar ("Playlist" button on Home, Movies and Series) closes with Left or Right, as well as with Back.
- Marker: `closeOnSide = true` in `app/src/main/java/com/ipvio/stream/Header.kt`
- Marker: `if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) { onDismiss(); true } else false` in `app/src/main/java/com/ipvio/stream/SectionPlaylistUi.kt`
- Test steps: open the "Playlist" list on Home, press Left: it closes. Same on Movies and Series (the area playlist pill).
- Status: not device tested.

### B-017 Sports Hub: the games of each league appear as soon as the league answers (T-077)

- Expected: the day view shows the games of the leagues that have already answered, instead of waiting for all leagues.
- Marker: `got[l.path] = part` in `app/src/main/java/com/ipvio/stream/SportHub.kt`
- Test steps: open Sports Hub with several leagues on; the first games appear before the slowest league has answered.
- Status: not device tested. Known: the first open after an app start still waits for the first answer (no start-up prefetch yet).

### B-018 Profiles: a new profile can get a PIN at once (T-078)

- Expected: "Add profile" asks for an optional 4-digit PIN, entered twice. With a PIN the new profile is locked: it asks for the PIN
  when it is opened from the picker, and adult content is hidden there. Back leaves it without a PIN.
- Marker: `Parental.setPinFor(ctx, pinFor, p)` in `app/src/main/java/com/ipvio/stream/SettingsHub.kt`
- Marker: `fun confirmed(first: String, second: String): Boolean` in `app/src/main/java/com/ipvio/stream/ParentalLogic.kt`
- Test steps: Settings > Profiles > Add profile: enter 1234, then 1235: "PINs do not match". Enter 1234 twice. Back to the picker, open the new profile: the PIN is asked. Wrong PIN refused. Add another profile and press Back at the PIN step: it opens without asking.
- Status: JVM tests of the check pass (`ParentalLogicTest`, `DictT078Test`). Not device tested.

### B-019 Profiles: PIN per profile, lock icon, change PIN (T-079)

- Expected: "Add profile" does not ask for a PIN any more. Each profile row has "Add PIN" (or "Change PIN" when it has one). A profile
  with a PIN shows a lock icon. The PIN prompt names the profile, e.g. "New PIN for „Profile 4“". Change PIN asks the current PIN first.
- Marker: `SmallPill(if (Parental.hasPinFor(ctx, p.id)) "PIN ändern" else "PIN hinzufügen")` in `app/src/main/java/com/ipvio/stream/SettingsHub.kt`
- Marker: `if (Parental.hasPinFor(ctx, p.id)) AppIcon(AIcon.Lock, Accent2, size = 22.dp)` in `app/src/main/java/com/ipvio/stream/SettingsHub.kt`
- Test steps: Settings > Profiles > Add profile: no PIN prompt. Profile row: "Add PIN", enter a PIN twice; the lock icon appears. "Change PIN": the old PIN first, then the new one twice. A wrong old PIN is refused.
- Status: texts tested (`DictT079Test`). Not device tested.

### B-020 Diagnostics: report to the phone; the log is one scroll area (T-079)

- Expected: "Am Handy öffnen" starts the transfer page (address, QR code and code), where "Letzten Absturzbericht anzeigen" shows the whole report as text to copy.
  The log is one focus stop: Down and Up scroll it, and at the end or the top the focus leaves the box.
- Marker: `PhoneImport { }.apply { crash = { phoneDiagReport(ctx) } }` in `app/src/main/java/com/ipvio/stream/SettingsHub.kt`
- Marker: `if (down && scroll.value >= scroll.maxValue) false` in `app/src/main/java/com/ipvio/stream/SettingsHub.kt`
- Test steps: Settings > Diagnostics: "Am Handy öffnen", scan the QR code on the phone, open "Letzten Absturzbericht anzeigen": the whole report is there. On the TV, Down reaches the log box in a few presses and scrolls to the end.
- Status: not device tested.

### B-010 Trakt sign-in on the phone: the login link opens in its own tab

- Expected: the code page stays open; the paste works after the login (not "The sign-in was not accepted").
- Marker: `target="_blank" rel="noopener"` in `app/src/main/java/com/ipvio/stream/PhoneImport.kt`
- Test steps: scan the Trakt QR code on the phone, sign in, paste the code.

### B-011 Sports Hub settings: one "Live results" switch

- Expected: one switch "Live results" on the Sports Hub settings page (25 Nov 2026).
- Marker: `ToggleRow("Live-Ergebnisse"` in `app/src/main/java/com/ipvio/stream/SportSettings.kt`
- Test steps: Settings > Sports Hub: the switch appears once.

### B-021 Playlist edit: the main server (address, Xtream login) can be changed; the settings move with it (T-082)

- Expected: in the edit window of a playlist the address can be changed. The new address is checked first (its list is loaded);
  if that fails, nothing changes and the message stays in the playlist settings. On success the content mode, refresh plan,
  backup servers, "shown additionally" state, user-agent option and sublists stay as they were. An active playlist is shown from the new address.
- Marker: `if (addressChanged) PlaylistStore.replaceAddressAsync(ctx, index, newAddress)` in `app/src/main/java/com/ipvio/stream/PlaylistEditDialog.kt`
- Marker: `multi = (multi - key(old)) + (if (shown) setOf(key(u)) else emptySet())` in `app/src/main/java/com/ipvio/stream/PlaylistStore.kt`
- Test steps: Settings > Playlists > Edit: change the address of the active playlist to a working one: the list reloads from the new address, the name, content mode and backup servers stay. Enter an invalid address: a message appears and the playlist stays. Enter an address that does not answer: the message "The new address could not be loaded" appears and the old list stays.
- Status: not device tested.

### B-022 Playlist settings: "Edit with phone" edits all playlists on the phone (T-082)

- Expected (T-085): the content modes on the phone page are English: "Live TV + movies & series", "Live TV only", "Movies & series only" (marker: `val modes = PhoneEditLogic.MODE_LABELS`).
- Expected: the phone page also takes a Stalker portal (portal address and MAC address) and edits Stalker playlists with their own fields (28 Nov 2026).
- Expected: "Edit with phone" appears next to "Reload active playlist" and below "Reload playlist from scratch". It shows an address and a four-digit code. On the phone the page "/edit" lists all playlists; name, address, content and backup servers can be saved with the code. Saving applies the change on the TV.
- Marker: `PillButton("Mit Handy bearbeiten", light = true) { phoneEdit = true }` in `app/src/main/java/com/ipvio/stream/SettingsHub.kt`
- Marker: `"POST /edit/save" -> {` in `app/src/main/java/com/ipvio/stream/PhoneImport.kt`
- Test steps: Settings > Playlists: "Edit with phone", scan or type the address on the phone, enter the code: all playlists are listed. Change the name and the content of one playlist and save: the TV shows the new name after a moment. A wrong code is refused.
- Status: not device tested. Phone page texts are English only (as on the other phone pages). Stalker: the phone page sends the stored portal address; the TV shows it like any playlist.

### B-023 Playlist edit for Stalker portals; diagnostics lines in the log; Stalker EPG probe (T-083)

- Expected: the edit window of a Stalker playlist shows portal address, MAC address, serial number and device IDs (no raw address). Invalid values show "Portal address or MAC address is not valid." and nothing changes.
- Expected: the playlist lines (cache, parsed, stored list, load failed) appear in Settings > Diagnostics > Log.
- Changed by B-056: the "Stalker EPG probe" log line is gone; it cost one extra portal request after every list load and was diagnostics only.
- Marker: `if (stalker == null) Field(address, { address = it; addressErr = null }, "Adresse der Playlist")` in `app/src/main/java/com/ipvio/stream/PlaylistEditDialog.kt`
- Marker: `Diag.note("$step: $msg")` in `app/src/main/java/com/ipvio/stream/PlaylistDiag.kt`
- Test steps: Settings > Playlists > Edit on a Stalker playlist: the four fields are there; change nothing and press Apply. Open Settings > Diagnostics > Log after a start: "parsed", "cache" or "stored list" lines are there,.
- Status: not device tested.

### B-024 Downloads: storage place can be chosen (internal storage or SD card / USB stick); moving them restarts the app (T-084)

- Expected: Settings > Storage shows "Download location" with the places and their free space. Choosing another place shows the
  move button. Moving copies all downloads of the profile, then the app restarts and the downloads play from the new place.
  Refused while a video plays or a download runs ("Stop playback before moving the downloads." / "Pause or wait for the running downloads…").
  If the copy fails, the downloads stay at the old place.
- Marker: `suspend fun moveTo(c: Context, base: File): String?` in `app/src/main/java/com/ipvio/stream/DownloadStore.kt`
- Marker: `if (chosen != current) {` in `app/src/main/java/com/ipvio/stream/DownloadUi.kt`
- Test steps: Settings > Storage: with a finished download, choose the SD card, press "Move and restart": the app restarts; the download is still listed and plays. Choose the internal storage again: same result. With a download running, the move is refused with the message. Check the free space on the SD card: the downloads are there in the app folder of the SD card.
- Status: not device tested.

### B-025 Downloads page: one row per series (episodes below), play from the list; pause and resume keep the focus (T-085)

- Expected: the Downloads tab shows one row per series ("Folgen anzeigen" opens its episodes, sorted by season and episode) and one row per movie with "Abspielen". Pause and resume are one button: "Pausieren" becomes "Fortsetzen" at once and back, and the focus stays on it.
- Marker: `if (DownloadGroupLogic.seriesName(list.first().title) != null) {` in `app/src/main/java/com/ipvio/stream/DownloadUi.kt`
- Marker: `run { DownloadStore.version }` in `app/src/main/java/com/ipvio/stream/DownloadUi.kt`
- Expected (T-085 fix): when a series opens, the cursor is on the first episode; OK on its title plays it.
- Test steps: Downloads tab with a series and a movie: the series is one row; "Folgen anzeigen" lists its episodes, the cursor is on the first episode; Back returns. Movie: "Abspielen" starts it. In Settings > Storage, press "Pausieren" on a running download: the focus stays on the button, it reads "Fortsetzen"; press it: it reads "Pausieren" again without leaving the page.
- Status: not device tested.

### B-026 Series: back from the player opens the season and episode that played last (T-085)

- Expected: after playing an episode and pressing Back, the detail page shows that season and highlights that episode (as Live TV keeps the last channel).
- Marker: `val retVer = DetailReturn.version` in `app/src/main/java/com/ipvio/stream/DetailScreen.kt`
- Test steps: play episode 5 of season 3, press Back: season 3 is open and episode 5 is focused. Play another season first, then open the series again: the last played episode is still used.
- Status: not device tested.

### B-027 Downloads: finished downloads stay in the list after a restart; they play and can be deleted (T-086)

- Expected: every finished download is listed in the Downloads tab and in Settings > Storage, also after the app restarts. "Abspielen" plays it from its file; "Löschen" removes it from the list and its file. A download whose file is gone shows "Datei fehlt" and cannot be played.
- Marker: `val fromList = DoneListLogic.missingFrom(` in `app/src/main/java/com/ipvio/stream/DownloadStore.kt`
- Marker: `if (d.state == Download.STATE_COMPLETED) recordDone(d)` in `app/src/main/java/com/ipvio/stream/DownloadStore.kt`
- Test steps: finish a download, restart the app: it is still listed. Play it from the Downloads tab. Delete it: it disappears, and after a restart it is still gone. An entry whose file was removed by hand shows "Datei fehlt".
- Limit: for HLS downloads, deleting a download the engine no longer knows removes only its playlist from the cache; the segment files may stay until the cache is cleared.
### B-030 Trakt sign-in on the phone: a failed try can be repeated, the reason is named (T-090)

- Expected: a wrong or late paste does not end the sign-in on the TV; "Try again" on the phone page reuses it. A second send after a successful sign-in says "Signed in". The pasted text may be `code|state` or the whole helper page address. The page names the reason.
- Marker: `TraktLogic.checkAttempt(p, returnedState, nowMs)` in `app/src/main/java/com/ipvio/stream/TraktSignIn.kt`
- Marker: `TraktLogic.isTemporaryHttp(r.code)` in `app/src/main/java/com/ipvio/stream/TraktAuth.kt`
- Marker: `fun traktFailure(` in `app/src/main/java/com/ipvio/stream/PhoneImport.kt`
- Test steps: see `docs/tasks/T-090-trakt-sign-in-robustness.md`.
- Status: not device tested.

### B-031 Apple-style movie page: one entry per movie, language choice across copies

- Expected: with "Apple-style home" on, a movie opens the new page. Play starts the copy in the chosen language (remembered per movie, otherwise the profile's languages, otherwise the first copy). The language button lists every copy found (also after a quiet provider search for the title). Resume continues whichever copy was watched.
- Marker: `if (General.appleHome && d.kind == Kind.MOVIE) AppleMovie(` in `app/src/main/java/com/ipvio/stream/MainActivity.kt`
- Marker: `val opt = LangVersionsLogic.choose(options, chosen, prefs)` in `app/src/main/java/com/ipvio/stream/AppleDetail.kt`
- Test steps: open a movie that exists in Hindi and as a Hindi dub in another category: one language button, both listed. Pick one, Back, open again: the same language is selected. Play, stop halfway, open again: "Resume" is shown. Turn "Apple-style home" off: the classic page opens.
- Status: not device tested.

### B-032 Apple-style series page: seasons, episodes with progress, resume

- Expected: with "Apple-style home" on, a series opens the new page (placeholder series load their episodes first, with "Try again" on an error). Moving onto a season pill shows its episodes. Episodes show their picture, name and progress; holding OK on an episode marks it watched or not watched. "Resume S E" continues the last episode; a half-watched episode resumes where it stopped. Back from the player opens the season that played last.
- Marker: `else if (General.appleHome && d.kind == Kind.SERIES) AppleSeries(` in `app/src/main/java/com/ipvio/stream/MainActivity.kt`
- Marker: `val retSE = remember(item.id, retVer) { DetailReturn.take(item.id)` in `app/src/main/java/com/ipvio/stream/AppleSeries.kt`
- Test steps: open a Stalker series: "Loading episodes…", then the page. Move across the season pills: episodes change. Play S2 E3, Back: season 2 is shown. Hold OK on an episode: "Watched" appears. Open the series again: "Resume S2 E3".
- Status: not device tested.

### B-033 Apple-style player controls for movies and episodes

- Expected: with "Apple-style home" on, the controls of a movie or episode show Back and the title at the top, the timeline with elapsed and remaining time, "Ends at", -10 / play-pause / +10 in the middle (previous and next episode around them for series), and "Audio and subtitles", "Episodes" and the settings button on the right. Every button does what the classic one did; Up from the buttons goes to the timeline, Down hides the controls. Live TV and archive playback keep the classic controls.
- Marker: `val appleVod = General.appleHome && !cur.live && cur.archive == null` in `app/src/main/java/com/ipvio/stream/PlayerScreen.kt`
- Test steps: play a movie, press OK: the new controls show, focus on play/pause. Left/Right on the timeline seeks; Down from the timeline goes to the buttons. "Audio and subtitles" opens the tracks menu. In a series, next episode plays the next one. Live TV: the classic controls.
- Status: not device tested.

### B-034 Apple-style Live TV: categories, channel rows, live preview

- Expected: with "Apple-style home" on, Live TV shows the categories on the left (Favorites, All channels, the genres, then TV guide and channel search, recordings and own lists, then the provider categories, then playlists, multi view and "New channel list"), the channels in the middle (number, logo, name, what is on, progress) and on the right the live preview with sound while the focus is in the channel list, what is on now and next, and "Watch full screen". It opens on the last used category. Holding OK on a channel opens its menu; Up on the first category goes to the last one.
- Marker: `if (General.appleHome) { ApLiveCatRow(label, count, selected, modifier, onFocus, onRight, onFav, raw, floating, onClick); return }` in `app/src/main/java/com/ipvio/stream/LiveTab.kt`
- Marker: `listOf(FAV_CAT, "ALL") + orderedCats.filter { LiveGenre.isGenreKey(it) }` in `app/src/main/java/com/ipvio/stream/LiveTab.kt`
- Test steps: open Live TV: All channels (or the last category) is shown. Move into the channels: after a moment the preview plays with sound. "Watch full screen" and OK on a channel start it. Back from the player: the same channel is focused. Hold OK on a channel: the menu opens. Up on Favorites: the last row is focused. Turn "Apple-style home" off: the classic Live TV with "Start".
- Status: not device tested.

### B-035 Apple-style TV guide colours

- Expected: with "Apple-style home" on, the TV guide uses the Apple look: the focused show and channel are white with dark text, shows on now are a lighter glass, the now line is red, no frames. Keys, reminders and archive work as before.
- Marker: `if (ap) Modifier.background(if (bf) Color.White else if (isNow) lerp(BlockBase, Color.White, .16f)` in `app/src/main/java/com/ipvio/stream/PlayerGuide.kt`
- Test steps: open the TV guide from Live TV: move across shows; the focused one is white and readable; OK on a later show sets a reminder; OK on a show on now switches to the channel.
- Status: not device tested.

### B-036 Apple-style search: keyboard, voice, recent, results

- Expected: with "Apple-style home" on, the search tab shows the typed text, an A–Z and 0–9 keyboard, Space and Delete (holding OK on Delete clears everything), "Just say it" (voice search, only when the device has it), recently searched names, popular titles, and one grid of results (movies, series, channels). The provider is searched too for titles not loaded yet. Opening a result saves the search.
- Marker: `if (General.appleHome) { AppleSearch(tab, onOpen); return }` in `app/src/main/java/com/ipvio/stream/SearchScreen.kt`
- Test steps: open Search: the focus is on "A". Type "dri": results appear; "Looking on your provider too…" shows briefly and more titles may appear. Hold OK on Delete: the text is cleared. Open a result, Back: the result is focused again; the name is under "Recently searched".
- Status: not device tested.

### B-037 Apple-style settings: six sections, full settings behind Advanced

- Expected: with "Apple-style home" on, Settings shows Profiles (switch, add, manage), Language (movie language and second choice, saved per profile; menus open the classic language page), Subtitles (on/off, text size, language), Parental controls (PIN, hide adult categories), Updates (version, check now, check automatically) and Advanced. Advanced asks for the parental PIN when one is set, then offers playlist, reload, TMDB key, player, diagnostics, the "Apple-style look" switch and "All settings" (the complete classic settings; Back returns). The profile circle opens the Profiles section.
- Marker: `tab == MenuLogic.SETTINGS && apple -> AppleSettings(tab, onAdd, reload)` in `app/src/main/java/com/ipvio/stream/HomeScreen.kt`
- Marker: `if (Parental.verify(ctx, pin)) { unlocked = true; true }` in `app/src/main/java/com/ipvio/stream/AppleSettings.kt`
- Test steps: open Settings: move through the sections, the right side follows. Language: change "Movie language" to Hindi; open a movie that has Hindi and English copies: Hindi is chosen. Subtitles: turn on, play a movie with subtitles: they show. Advanced with a PIN set: the PIN pad shows; a wrong PIN shows a message; the right PIN opens it. "All settings" opens the classic settings; Back returns to the simple page.
- Status: not device tested.

### B-038 Apple-style categories page with "See all"

- Expected: with "Apple-style home" on, the categories page of Movies and Series shows the category list in the Apple look and a 6-column poster grid with title and year. The last tile "See all" (with the number of titles) opens the whole category. Filter and sorting stay; the view and column choices are hidden (always the list with posters). Menu key / long OK on a provider category still moves it or makes it private.
- Marker: `if (General.appleHome) item(key = "seeall") {` in `app/src/main/java/com/ipvio/stream/CategoriesScreen.kt`
- Test steps: open Movies: categories with posters on the right. Move into the grid; Left from the first column returns to the same category. Go to the last tile "See all 852 titles": OK opens the full list. Long OK on a category: the move menu opens.
- Status: not device tested.

### B-039 Apple-style "Who's watching?"

- Expected: with "Apple-style home" on and several profiles, the start screen shows big coloured circles with the first letter, the names below, and "Add profile". The active profile is focused. A locked profile still asks for its PIN.
- Marker: `if (General.appleHome) { ApProfilePicker(start, first, pick); return }` in `app/src/main/java/com/ipvio/stream/Profiles.kt`
- Test steps: with two profiles, start the app: the circles show, the last used one is focused; OK opens it. "Add profile" adds one.
- Status: not device tested.

### B-040 Person page: every filmography title takes the focus; titles not loaded yet can be found on the provider

- Expected: in the filmography of an actor every card can be focused, so the grid scrolls through all titles. Titles in the playlist are matched also by cleaned title ("Title (2026) 4K"). A title that is not loaded shows "Not loaded yet"; OK asks the provider for it (one search) and opens it when found, otherwise the card says "Not on your provider".
- Marker: `MissingCard(e, mod, finding == key, key in notFound) { onFind(e) }` in `app/src/main/java/com/ipvio/stream/CastUi.kt`
- Marker: `fun findCopy(title: String, year: Int?, isTv: Boolean, cands: List<Item>): Item?` in `app/src/main/java/com/ipvio/stream/PersonFilmoLogic.kt`
- Test steps: open a movie, then an actor (e.g. Brad Pitt): Down moves through all rows of the filmography. On a "Not loaded yet" title press OK: "Looking on your provider…", then the movie page opens if the provider has it. A title the provider does not have says "Not on your provider".
- Status: not device tested.

### B-041 Apple home: posters only, one Continue watching card per title, hero text fades when scrolling

- Expected: every row of the Apple home shows posters (no scene pictures). Continue watching shows each title once even when several copies were watched (the most recent one), with title and time left below; holding OK removes all copies. The hero text fades out as the page scrolls, so it never runs under the top bar.
- Marker: `val shown = remember(list) { list.distinctBy { keyOf(it.second) } }` in `app/src/main/java/com/ipvio/stream/AppleUi.kt`
- Test steps: watch a movie from two categories (e.g. Hindi and Hindi dub): Continue watching shows it once. Hold OK on it: it is gone, no copy appears. Move down to the rows: the hero text fades, nothing overlaps the top bar. All rows show posters.
- Status: not device tested.

### B-042 Apple series page: Stalker series load season by season

- Expected: with "Apple-style home" on, a Stalker series whose seasons need their own requests opens with its season list and only the season to continue (or the first season). Moving onto another season loads it after a short pause ("Loading episodes…"); a long season loads about 120 episodes at a time, the next part when the focus nears the end of the row ("Loading more episodes…"). The classic page and the phone remote still load every episode (they finish a series opened season by season). In Apple mode the player loads only the playing season.
- Marker: `val r = LazySeries.loadLazy(ctx, item, w)` in `app/src/main/java/com/ipvio/stream/AppleSeries.kt`
- Marker: `fun seasonStep(plan: SeasonPlan, season: Int, part: SeasonPart): Pair<List<Episode>, SeasonPart>?` in `app/src/main/java/com/ipvio/stream/StalkerApi.kt`
- Test steps: open a big series (e.g. Bigg Boss): the page opens quickly with all season buttons. Move to another season: after a moment its episodes show. In a long season, move right to the end: more episodes load. Play an episode, Back: same season. Turn the Apple look off and open the series: all episodes load as before.
- Limit: next-episode autoplay in the player stays inside the loaded season.
- Status: not device tested. No JVM test: the paging talks to the portal (network); covered by the device steps above.

### B-043 Copies of a title: which names count as the same movie

- Expected: copies are merged when their cleaned names match: brackets, provider prefixes ("EN - ", "IN| "), quality and dub tags are removed anywhere; language words, "HD"/"SD"/"CAM" and a release year (1900–2029) only after the first word. So "Leo Hindi Dubbed" = "Leo", "IN| Jawan" = "Jawan", "Pathaan 2023" = "Pathaan", but "English Vinglish", "Hindi Medium", "New Moon", "Blade Runner 2049" and "1917" keep their own names.
- Marker: `return head.value + " " + YEAR.replace(LATE_TAGS.replace(rest, " "), " ")` in `app/src/main/java/com/ipvio/stream/LangVersionsLogic.kt`
- Test steps: open "Leo" from a Tamil category: the language button lists the Hindi dub. Search "moon": "New Moon" and "Moon" are separate posters. JVM tests: `LangVersionsLogicTest`.
- Status: not device tested.

### B-044 tvOS-style home screen: Top Shelf, glass dock, tiles

- Expected: with the Apple look on, Home is the tvOS-style tile screen without a bar on top. The glass dock holds For You, Movies, Series, Live TV and Search; below come My List, Hindi, South Dubbed, Kids, 4K HDR, Sports, News, Music, Recently Added (each only when it has titles or channels), Refresh lists and Settings. The Top Shelf above shows what the focused dock tile holds: For You = picture carousel (Left/Right switch, OK plays), Movies = Continue watching, Series = series carousel, Live TV = your channels, Search = recent searches and popular titles. For You opens the recommendation rows (Back returns). Back on the home screen goes to the first tile, then exits (with "press again" when that is on).
- Marker: `tab == 0 && apple && !forYou` in `app/src/main/java/com/ipvio/stream/HomeScreen.kt`
- Marker: `internal fun TvHome(` in `app/src/main/java/com/ipvio/stream/TvHome.kt`
- Test steps: start the app: the tiles show, focus on For You, the carousel above. Move to Movies: Continue watching appears above; Up focuses a card; OK resumes. Down to the second row: the page slides up. Hindi opens a list of Hindi titles; Sports opens Live TV on the sports channels. Back goes to For You; Back again exits. Turn the Apple look off: the classic home.
- Status: not device tested.

### B-045 Refresh lists really downloads the lists again

- Expected: the Refresh button (round arrow in the top bar of Movies and Series, the "Refresh lists" tile on the home screen and the "Refresh lists" row in the Control Center) downloads the movie, series and channel lists from the provider right now, even when a saved copy exists. The saved lists stay on screen meanwhile. A banner at the top right shows "Refreshing your lists…" with the current step, then "Lists updated · N new movies · N new series", "Lists are up to date · nothing new" or "Couldn't refresh…" (saved lists kept). A second press while it runs does nothing; a load that is already running is waited for. Episodes of opened series are fetched again.
- Marker: `suspend fun refreshNow(` in `app/src/main/java/com/ipvio/stream/PlaylistStore.kt`
- Marker: `object ListRefresh` in `app/src/main/java/com/ipvio/stream/ListRefresh.kt`
- Test steps: open Movies, move Up to the bar, press the round arrow: the icon turns and the banner shows the steps; afterwards the result line appears for a few seconds. Turn Wi-Fi off and press it again: "Couldn't refresh", the lists stay. Same from the home tile and from the Control Center.
- Status: not device tested.

### B-046 tvOS Movies and Series pages, glass tab bar, card focus

- Expected: with the Apple look on, Movies and Series show a big picture (Play, More info, My List), a row of buttons (Categories, All movies/series, New, Top rated and imported lists), then Continue watching, Top picks, Popular, New, My list, Recently watched, Top rated and the provider categories. Rows with a full page end in a "See all" card. The tab bar at the top is a glass pill (Home, Movies, Series, Live TV, Search) with the clock on the left and Refresh, Settings and the profile circle on the right; it fades out while the page is scrolled down and comes back when it gets the focus. Cards in the Apple screens grow and lift with a light sweep when focused (no white ring). Big titles use the tall display font.
- Marker: `tab in 1..2 && apple ->` in `app/src/main/java/com/ipvio/stream/HomeScreen.kt`
- Marker: `fun Modifier.tvLift(` in `app/src/main/java/com/ipvio/stream/TvLook.kt`
- Test steps: open Movies from the home tile: the big picture and the buttons show; Categories opens the category list; Down through the rows; the bar fades; Up to the top brings it back. Last card of "New movies" says "See all" and opens the full list. Same on Series.
- Status: not device tested.

### B-047 Control Center

- Expected: on the home screen and the Movies/Series pages the menu button (three lines) opens the Control Center at the right: time and date, the profiles (OK switches, the app restarts into that profile), Refresh lists, Sleep timer (Off, 15, 30, 60, 90 min; closes the app when the time is up), Subtitles on/off, Movie language, Kids lock (hides adult categories; turning it off with a PIN set points to Settings), Search and Settings. The profile circle in the top bar opens it too. Back closes it and the focus returns to where it was. Cards that use the menu button themselves (Continue watching: remove) keep doing that.
- Marker: `fun ControlCenterPanel(` in `app/src/main/java/com/ipvio/stream/TvControl.kt`
- Marker: `e.key == Key.Menu) { ControlCenter.open` in `app/src/main/java/com/ipvio/stream/HomeScreen.kt`
- Test steps: press the menu button on the home screen: the panel opens with focus on the first profile (or Refresh lists with one profile). Change the movie language and the subtitles, set a 15 min sleep timer (value counts down). Press Back: the panel closes, focus is back on the tile. Pick another profile: the app restarts into it.
- Status: not device tested.

### B-048 tvOS search: one row of keys

- Expected: with the Apple look on, Search shows what was typed in the middle at the top, one row of letter keys below it (the "123" key switches to digits and back with "ABC"), then Space, Delete (hold to clear) and "Say it" (voice, where available). Below: recent searches and popular titles, or the results as a grid of posters. The provider is also asked for titles not in the list.
- Marker: `ApKey(if (digits) "ABC" else "123"` in `app/src/main/java/com/ipvio/stream/AppleSearch.kt`
- Test steps: open Search: focus on "A". Type "pus": results appear. "123" shows the digits. Hold Delete: the text clears. "Say it" opens the voice search.
- Status: not device tested.


### B-050 Newest provider titles first: category rows and Recently Added

- Expected: on a Stalker portal the app keeps each movie's and series' "added" date from the provider. Every category row (Apple and classic Movies/Series pages, the home rows of provider categories), the category preview and tile on the Categories page, and the Boomer "New movies"/"New series" rows start with the newest titles by that date, the same order the category opens in. Without dates (plain M3U lists, portals that send none) they start with the last titles of the list, as the category page does. The "Recently Added" home tile opens every movie and series, newest first by date; without dates it opens the 40 newest in that order (not turned round). Settings > Diagnostics > Log says "Stalker: N of M movies and series have an added date" after each load.
- Marker: `private fun newestRow(` in `app/src/main/java/com/ipvio/stream/HomeScreen.kt`
- Marker: `fun addedSeconds(` in `app/src/main/java/com/ipvio/stream/StalkerLogic.kt`
- Marker: `fun openRecent()` in `app/src/main/java/com/ipvio/stream/HomeScreen.kt`
- Test steps: press "Refresh lists" once after the update. Open Movies: each category row starts with the provider's newest movies (compare with the same category in the provider's own app or STBEmu). Open a category: the first titles match the row. Open the "Recently Added" tile on the home screen: the newest movies and series of all categories come first. Settings > Diagnostics > Log shows the "added date" line with a number above 0.
- Status: not device tested.

### B-051 Provider "added" date: date filters, "Added" text, newest page on open, Back

- Expected: when the provider sends added dates, the Sort menu of a category or list also offers "Added today", "Added yesterday", "Added this week", "Added last week" and one "Added in <month>" entry per month that has titles (newest month first). A date filter shows only the titles the provider added in that window, newest first, and loads older pages of a Stalker category until the window is complete; a chip removes the filter. Title cards, the expanded card and the movie and series pages show "Added today", "Added yesterday" or "Added <date>" from the provider's own date; a title without a date shows no such text and no date filters appear when no title has one. Each time a Stalker category opens, its newest page is fetched again (at most once every 10 minutes per category) and new uploads join the front of the category. Back in a category list (Browse) leaves it at once; the Menu key goes to the filters. Back on the Categories page leaves from the list in one press. After the update a Stalker list without any dates is downloaded again once, by itself.
- Marker: `object AddedDateLogic` in `app/src/main/java/com/ipvio/stream/AddedDateLogic.kt`
- Marker: `fun headChunk(` in `app/src/main/java/com/ipvio/stream/StalkerApi.kt`
- Marker: `BackHandler { onBack() }` in `app/src/main/java/com/ipvio/stream/BrowseScreen.kt`
- Test steps: wait about a minute after the update (the list downloads again once). Open a movie category, open Sort: the date entries and months are there; pick "Added this week": only this week's uploads show, newest first. Cards show "Added …". Press Back in the category: it closes in one press. On the Categories page Back goes home in one press. Check a title the provider uploaded today: it is first in its category and says "Added today".
- Status: not device tested.

### B-052 History on Movies and Series, kept after restarts; dock slides down on the Top Shelf

- Expected: the Movies and Series pages (Apple look) start with a "History" row of the titles watched in that tab, newest first, with "See all". The history keeps its own copy of each watched title, so titles from category pages loaded on demand still show in History, Continue watching and My list after the app restarts. On the tvOS home, moving Up from the dock to the Top Shelf slides the dock and the rows below down out of the picture so they no longer cover the title and Play; Down brings them back.
- Marker: `object HistoryItemsLogic` in `app/src/main/java/com/ipvio/stream/HistoryItemsLogic.kt`
- Marker: `ApRow("hr$tab", "History", histK)` in `app/src/main/java/com/ipvio/stream/HomeScreen.kt`
- Marker: `label = "tvdock"` in `app/src/main/java/com/ipvio/stream/TvHome.kt`
- Test steps: watch a movie and an episode of a series from deep in a big category, close the app fully and open it again. Movies and Series each show the title in "History" at the top. On the home screen focus Series in the dock and press Up: the dock slides away and the Play button is free; press Down: it comes back.
- Status: not device tested.

### B-053 Mom's phone: pairing by QR code

- Expected: TV Settings has a "Mom's phone" section between Updates and Advanced. "Pair Mom's phone" shows a QR code with three steps and router tips for 5 minutes; the TV needs a portal (Stalker) login. Scanning it on the phone and tapping "Open IPVIO Stream" copies the login and the saved lists from the TV, then the phone app restarts with the TV's lists. The TV then shows the paired phone, who is watching, and "Unpair" (press twice). Unpair on the phone removes the copied login and lists.
- Marker: `5 -> ApMomPhone { toast = it }` in `app/src/main/java/com/ipvio/stream/AppleSettings.kt`
- Marker: `android:host="pair"` in `app/src/main/AndroidManifest.xml`
- Marker: `fun pairWith(c: Context, link: String): String` in `app/src/main/java/com/ipvio/stream/Handoff.kt`
- Marker: `android.permission.ACCESS_LOCAL_NETWORK` in `app/src/main/AndroidManifest.xml`
- Marker: `Handoff.isPhone && !Handoff.localNetworkAllowed(ctx) -> NearbyCard()` in `app/src/main/java/com/ipvio/stream/HandoffUi.kt`
- Test steps: on the TV open Settings > Mom's phone > Pair Mom's phone. Scan with the S25 camera, tap the link, tap "Open IPVIO Stream". The phone shows "Pairing with the TV…", then restarts and shows "Playing on the TV". The TV's settings show the phone's model. With guest Wi-Fi on the phone, pairing says it can't reach the TV and names isolation. On Android 17 the phone first asks to allow "Nearby devices"; if that is denied, pairing explains why and "Try again" opens the app settings. Turning "Nearby devices" off later shows "Allow Nearby devices" on the paired phone.
- Status: not device tested.

### B-054 One device at a time: Watch on phone / Watch on TV

- Expected: only the device that holds the key talks to the provider. The other shows a full-screen lock card ("Playing on Mom's phone" with "Watch on TV" on the TV, "Playing on the TV" with "Watch on phone" on the phone); Back sends the app to the background. Pressing the button stops the other device first (player closed, provider session forgotten), waits 3 seconds, then continues the same movie or episode at the same position (live channels start live). If the other device does not answer, the first press says so and nothing starts; a second press within 30 seconds starts anyway. A TV app that starts while the phone holds the key shows the lock card before any provider request.
- Marker: `if (!Handoff.mayUsePortal()) return null` in `app/src/main/java/com/ipvio/stream/StalkerApi.kt`
- Marker: `if (Handoff.blocksHost(chain.request().url.host))` in `app/src/main/java/com/ipvio/stream/DevicePerf.kt`
- Marker: `!Handoff.holdsKey -> LockCard()` in `app/src/main/java/com/ipvio/stream/HandoffUi.kt`
- Marker: `fun winner(a: KeyState, b: KeyState): KeyState` in `app/src/main/java/com/ipvio/stream/HandoffLogic.kt`
- Test steps: play a movie on the TV, press "Watch on phone" on the phone: the TV closes the player and shows the lock card, the phone starts the movie at the same minute after about 3 seconds. Press "Watch on TV" on the TV: the phone closes, the TV continues. Close the phone app and press "Watch on TV": the first press explains, the second starts. Turn the Fire TV off while the phone plays, turn it on and open the app: it shows the lock card.
- Status: not device tested.

### B-055 Phone: home Wi-Fi only, lists from the TV, full screen

- Expected: the paired phone plays only on the home Wi-Fi saved at pairing (checked by the router's address and network range); off it, or when Wi-Fi drops, the player closes and a card asks to connect to the home Wi-Fi. The app is bound to the Wi-Fi network, so it never uses mobile data. Leaving the app stops playback. The phone never downloads lists from the provider; after the TV refreshes its lists, the phone copies the new files and uses them on the next start. Sideways screens on a phone use the whole screen.
- Marker: `fun mayDownloadList(): Boolean` in `app/src/main/java/com/ipvio/stream/Handoff.kt`
- Marker: `Handoff.copiedList(u)` in `app/src/main/java/com/ipvio/stream/PlaylistStore.kt`
- Marker: `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE` in `app/src/main/java/com/ipvio/stream/MobilePrefs.kt`
- Test steps: while the phone plays, turn off its Wi-Fi: the player closes and "Connect to your home Wi-Fi" shows; mobile data does not start playback. Refresh lists on the TV, then press "Watch on phone" and restart the phone app: the new titles show. Status bar and navigation bar are hidden; a swipe from the edge shows them.
- Status: not device tested.

### B-056 Full code review fixes: handoff, fewer portal requests, remote focus (QA review)

- Expected: while the phone holds the key, the TV sends nothing to the provider: running downloads pause, recordings stop, list downloads wait, and portal requests already on the way are cancelled. Downloads go on by themselves when the TV gets the key back. A list download never starts on the device without the key.
- Expected: two screens that need the portal at once share one sign-in instead of signing in twice; a failed page asks the portal to sign in again only when the portal said the sign-in expired.
- Expected: the remote focus always lands somewhere after a page opens; if the first button is not ready, the next try or a fallback button gets it. Search results and rows never show the same title twice.
- Expected: a list import that read nothing, or that ran before the playlist loaded, keeps the lists from the last import.
- Marker: `fun pauseForHandoff(c: Context)` in `app/src/main/java/com/ipvio/stream/DownloadStore.kt`
- Marker: `private val loginLocks` in `app/src/main/java/com/ipvio/stream/StalkerApi.kt`
- Marker: `fun shouldReplace(rowsRead: Int, playlistSize: Int): Boolean` in `app/src/main/java/com/ipvio/stream/ListImport.kt`
- Test steps: with a movie downloading on the TV, press "Watch on phone": the download pauses and the TV log shows no portal requests; press "Watch on TV": the download continues. Open a movie page and the search many times with the remote: the focus is always on a button. Import an empty file in Settings > Import lists: the earlier lists stay.
- Status: not device tested.
