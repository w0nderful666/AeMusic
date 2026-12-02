# Changelog

All notable changes to **AeMusic** (Android app) are documented in this file.

## [0.3.3] — Android `vc31` Queue Window Pagination

### Android (`0.3.3`, `versionCode = 31`)
- **Configurable Queue Display Pagination (`QueueWindowPolicy`, `LibraryScreen`, `NowPlayingScreen`)**:
  - Added windowed display pagination anchored around `currentIndex` for both the Library live active queue and the Player queue bottom sheet, keeping the full `PlaybackConnection` playback order, shuffle, repeat, and locate-current behavior intact while preventing UI jank on ultra-long queues.
  - Added on-demand `"Load previous N"`, `"Load N more"`, and `"Show all"` controls (`QueueWindowPagerBar`) alongside range indicators and accurate locate-current expansion when the playing track sits outside the currently expanded window.
- **Settings & Backup Parity (`AudioPlaybackSettingsScreen`, `AppUiPreferences`, `SettingsBackupManager`)**:
  - Added configurable **Queue page size** options (`25`, `50` default, `100`, `Unlimited`) using `AeFilterChip` in Playback & Queue settings, persisted in `AppUiPreferences`, and round-tripped in zero-secret `SettingsBackupManager` exports/imports.

---

## [0.3.2] — Android `vc30` UI & Liquid Glass Visual Polish

### Android (`0.3.2`, `versionCode = 30`)
- **Queue Drag Handle & Swipe Background Fix (`LibraryScreen`)**: guarded `SwipeToDismissBox` background rendering so the delete strip (`errorContainer` + trash icon) only renders while actively swiping, and added an opaque sliding row shield during swipe/drag so the delete icon never bleeds behind the trailing `DragHandle`.
- **Lightweight Unified Section Actions (`AeSectionHeader`, Home, Search, Library)**: replaced heavy filled-pill section buttons with lightweight, borderless primary-tinted text actions across Home (`Manage`, `All N`), Search (`Expand`, `Load more`), and Library (`Expand`, `New`, `Shuffle`).
- **Liquid-Glass-Aware `AeFilterChip` & Search Capsule (`SearchScreen`, `LibraryScreen`, `TrackAndPlaylistContextSheets`)**: introduced `AeFilterChip` adapting smoothly between Liquid Prism Glass specular rims and Material 3 capsules; wrapped the Search bar inside a capsule `AeSurface(Raised)` with borderless input styling; removed the redundant online-scope caption; and adopted `AeFilterChip` across Search source/category/history rows, Playlist Sort bars, and Offline filter chips.
- **Consistent Bottom Sheet Insets (`TrackAndPlaylistContextSheets`, `TrackTrimSheet`)**: added uniform `AeSpacing.lg` horizontal padding and `navigationBarsPadding()` to song/playlist long-press sheets, cover picker, merge picker, and intro/outro trim sheets so artwork and action rows stay cleanly inset from screen edges.

---

## [0.3.1] — Android `vc29` Backup, Library & Discovery

### Android (`0.3.1`, `versionCode = 29`)
- **Seamless Zero-Secret Device Migration & WebDAV Full Backup**:
  - Extended `SettingsBackupManager` to export, preview, and restore play history (`maxOf` merged counts/timestamps), audio listening settings (night attenuation, loudness normalization, sleep timer), per-track lyric offsets, search sources/history, playback cache size limits, playlist aliases/sort modes/visit statistics (`PlaylistOrganization`), and `portableSnapshotIds`, plus non-secret WebDAV/Navidrome endpoints when migrating onto a blank device (passwords remain Keystore-only).
  - Added SAF local `.json` file export (`CreateDocument`) and `.json` import (`OpenDocument`, 10 MiB limit) in Storage & Backup settings, and upgraded WebDAV cloud backup/restore to full JSON payloads with legacy playlist array backward compatibility.
- **Discovery & Playlist Management Polish**:
  - Added frequent-first visit sorting (`sortByFrequentVisits`) and inline expandable 3-column grids (`Expand` / `Collapse`) for Search Toplists & Playlist Square.
  - Added long-press playlist menus on discovery cards and top-right Edit controls inside playlist details with one-tap "Use first song cover" selection, Library shortcut pinning, and "Copy to local editable playlist".
  - Added compact `PlaylistSortBar` (`Default`, `Title`, `Artist`, `Newest`, `Oldest`) inside both online and local playlist details.
- **Library Refactor — Merged Offline Library & Live Playback Queue**:
  - Merged local device tracks and completely cached online tracks into **"Local & Cached"** (`system:offline_library`) with `All` / `Local` / `Cached` filter chips and per-playlist sorting.
  - Added capped inline 3-column playlist shelf expansion (`9` cards initial with "Show all" toggle) and editable/sortable local playlists.
  - Transformed the lower Library section into the live active **Playback Queue** synchronized across playback sources, featuring swipe-to-remove with inline Undo and trailing drag-handle vertical reordering (`DragHandle`).
- **Home Refinements**:
  - Expanded customizable Quick Shortcuts up to `9` items (including `Local & Cached` and local playlists) and capped Home previews for Liked Songs and Local Library (sorted newest first by `MediaStore.DATE_ADDED` / favorite timestamp) to `5` tracks with direct `"All N"` jumps into Library.

---

## [0.3.0] — Android `vc28`

### Android (`0.3.0`, `versionCode = 28`)
- **Clean Standard Versioning & Release Packaging**: adopted semantic `0.3.0` naming (`AeMusic-v0.3.0-internal.apk`, `AeMusic-v0.3.0-debug.apk`).
- **Suspected Non-Original Source Detection & Secondary Confirmation**: `SourceSelectionEngine` identifies suspected **Cover / Live / Remix / Instrumental / Speed-Modified / Artist Mismatch / Duration Mismatch** candidates (with Bilibili uploader title-match allowance), prioritizes clean studio originals in automatic fallback, labels candidates in the source picker, and prompts for secondary confirmation before manual switching.
- **Per-Track Intro/Outro Trim**: added persistent per-track start/end cutoffs (`TrackTrimSpec`, 3 s minimum span) with interactive seek/preview sheet accessible from song long-press menus, Player **More**, and Settings — without modifying the main Now Playing screen layout.
- **Queue Reordering & Artwork Hardening**: added queue up/down reorder buttons (`PlaybackConnection.moveQueueItem`), Player **More** loudness mode readout (`ReplayGain / R128` vs dynamic PCM16), hardened full-screen gallery cover saving (local `file://`, 20 MiB cap, safe HTTPS-preserving redirects, magic-byte image detection), and pre-restore organization import preview in Storage & Backup settings.

---

## [0.2.0-preview.23] (`vc27`)
- Eliminated the brief post-predictive-back touch dead zone via synchronized exit easing and scaled dismiss durations.
- Fixed CD artwork turntable rotation pivot offset on older Android devices/ROMs using pure 2D Skia canvas center drawing.
- Added `TrackDeduplicationEngine` to suggest duplicate tracks across sources while separating cover/live/remix variants.
- Added true ReplayGain (ID3 `TXXX`, FLAC/Vorbis, M4A) and Opus `R128_*` tag parsing with symmetric stereo PCM16 fallback, plus accurate Bilibili `deadline=` expiry calibration.

## [0.2.0-preview.22] (`vc26`)
- Restored cache-first disk playback across all quality tiers, pinned existing cached renditions safely during quality/source upgrades, and scoped cache identity cleanly per Bilibili part and cloud account.
- Updated `SourceSelectionEngine` to publish each resolved candidate immediately without blocking on slow peers.
- Added `TransitionTouchGuard` across overlay/back navigation transitions.

## [0.2.0-preview.21] (`vc25`)
- Unified circular CD appearance across Now Playing, bottom dock, and predictive-back transitions, plus clipped press states.
- Added optional long-press full-screen artwork preview & gallery export and secondary confirmation on un-favorite.
- Added concise song/playlist context menus, local-first track merge groups, consolidated play counts, and portable backup identifiers.

## [0.2.0-preview.20] (`vc24`)
- Added native QQ Music and Migu Music providers, multi-source lyrics/cover aggregation, Bilibili quality (`qn=127`/`64`) and music-section search improvements, header/cookie separation for media CDNs, and PCM16 real-time loudness equalization.

## [0.2.0-preview.19] (`vc23`)
- Fixed repeat-one & replay count tracking, hardened compatibility across older Android versions and OEM Keystores, added multi-source cover picker, upgraded Bilibili SPI/`try_look` handling, and delayed background preloading after playback stabilizes.

## [0.2.0-preview.18] (`vc22`)
- Fixed back-stack ownership inside nested playlist/WebDAV views, simplified player night-mode sheet, added current-track jump & refined alphabet index bar, and added WebDAV & discovery TTL caching.

## [0.2.0-preview.1] — Earlier Previews
- Initial Compose Material 3 & Liquid Glass architecture, Media3 offline cache, Android Keystore AES-GCM credential encryption, and WebDAV/Navidrome integration.
