# AeMusic (吟光音乐)

<p align="center">
  <strong>An Android music player built with Jetpack Compose, Material 3, Media3, and customizable Liquid Glass visual effects.</strong>
</p>

<p align="center">
  English · <a href="README.zh-CN.md">简体中文</a> · <a href="CHANGELOG.md">Changelog</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-v0.3.3-blue.svg" alt="Android Version" />
  <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-green.svg" alt="Platform" />
  <img src="https://img.shields.io/badge/Language-Kotlin%202.x-purple.svg" alt="Languages" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-blue.svg" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Core-Media3%20ExoPlayer-orange.svg" alt="Media3" />
  <img src="https://img.shields.io/badge/Security-Android%20Keystore%20AES--GCM-red.svg" alt="Security" />
  <img src="https://img.shields.io/badge/License-Apache%202.0-lightgrey.svg" alt="License" />
</p>

---

> [!IMPORTANT]
> **Project status**
>
> AeMusic `v0.3.3` is an actively developed open-source preview. Behavior may vary across Android versions, devices, and OEM ROMs, and experimental third-party provider compatibility may change without notice.

## 🌟 Key Features

### 🎨 Material 3, Liquid Glass & Smooth Motion
- **Material 3 / Jetpack Compose UI** with adaptive light, dark, and pure black OLED themes plus artwork-derived dynamic color palettes.
- **Customizable Liquid Glass Effects**: switch between clean Material surfaces and experimental glass highlights, blur, refraction, border sheen, and soft shadows.
- **Consistent Rotating CD Mode**: optional 2D Skia spindle-centered CD turntable synchronized between the Now Playing screen and bottom dock, keeping circular predictive-back transitions intact across Android API levels.
- **Safe Interaction Guards & Artwork Tools**: transition touch guards prevent accidental bleed-through taps during predictive back gestures; secondary confirmation prevents accidental un-favoriting; optional long-press full-screen artwork preview & gallery save (`Pictures/AeMusic`) and multi-source cover replacement.

### 🎵 Local Library & Experimental Multi-Source Playback
- **Local Audio Playback**: MediaStore scanning and Media3 playback across common formats, plus **WebDAV** and **Navidrome / Subsonic** personal cloud libraries.
- **Experimental Third-Party Providers**:
  - **NetEase Cloud Music**: account credential login, curated playlists, daily recommendations, and playable stream resolution.
  - **Bilibili**: music-partition discovery, multi-part (`#p=`) caching isolation, `qn=127`/`64` quality selection, real `deadline=` expiry parsing, and CDN mirror ordering.
  - **QQ Music & Migu Music**: cross-source search, synchronized lyrics, and quality-aware stream resolution.
- **Fast Progressive Source Switching & Cover Protection**:
  - First-available candidate racing delivers playable matches rapidly instead of waiting on slow peers.
  - Automatic detection flags suspected **Cover / Live / Remix / Instrumental / Sped-Up / Artist or Duration Mismatch** candidates and requires secondary confirmation in the source picker before switching.

> [!CAUTION]
> Third-party providers are compatibility and technical research integrations, not official clients or official SDKs. Users are solely responsible for complying with applicable laws, platform terms of service, and copyright rules.

### 🔊 Audio Quality, Cache & Loudness Normalization
- **Cache-First Offline Playback**: unified private Media3 cache (64 MiB – 16 GiB) serves completely cached tracks directly from disk even offline, pins prior cached renditions safely while switching quality, and separates Bilibili part keys and private cloud account scopes.
- **ReplayGain / R128 + Dynamic PCM16 Equalizer**: reads ID3 `TXXX`, FLAC/Vorbis, Opus `R128_*`, and M4A loudness tags when present and falls back to stereo-symmetric RMS equalization with soft-knee peak limiting for untagged streams.
- **Night Mode & Sleep Timer**: per-app −80 to 0 dB gain attenuation with 0.1 dB precision plus customizable sleep timers (pause, finish current track, or stop service).

### ✂️ Discovery, Library Queue, Trims & Seamless Backups
- **Merged Offline Library & Live Library Queue**: **Local & Cached** (`system:offline_library`) merges scanned device audio with completely cached online tracks (`All` / `Local` / `Cached` filters & per-playlist sorting), while the lower Library section mirrors the active **Playback Queue** with swipe-to-remove (+ inline Undo) and drag-to-reorder handles.
- **Queue Display**: configurable windows of 25, 50 (default), 100, or all tracks in the Library and player queues. Locate the current track and load more in either direction.
- **Discovery & Playlist Customization**: Toplists and Playlist Square sort frequently visited cards first, expand into inline 3-column grids, support long-press & top-right editing (custom names, one-tap "Use first song cover", Library pinning, and copy to local editable playlist), and expand Home Quick Shortcuts up to `9` slots with 5-track caps and direct `"All N"` Library links.
- **Per-Track Intro/Outro Trim**: set custom start/end playback bounds with preview seek controls via long-press context menus or Player **More** options (without altering the main Now Playing layout), including Repeat-One trimmed looping and dedicated Settings overview.
- **Smart Merge & Seamless Zero-Secret Backup**: merges duplicate sources with local-first playback and combined play counts, and exports/imports full zero-secret device-migration backups (`.json` files via SAF or full WebDAV sync covering play history, audio listening prefs, lyric offsets, trims, playlist metadata, search prefs, and `PortableTrackId` keys).

### 🔐 Security & Privacy
- **Encrypted Credential Storage**: saved provider cookies/tokens and cloud passwords use AES-GCM keys managed by Android Keystore where supported.
- **No Maintainer Relay**: AeMusic operates no central proxy or credential server; network requests go directly to user-configured services or compatible endpoints.

---

## 🏗️ Architecture

```text
app/src/main/java/com/aemusic/
├── app/                   # Application & AppContainer wiring
├── core/
│   ├── backup/            # JSON backup export, preview & restore
│   ├── cloud/             # WebDAV & Navidrome/Subsonic clients
│   ├── data/              # TrackOrganizationStore, PortableTrackIdentity, Deduplication
│   ├── database/          # Room entities, DAOs, migrations
│   ├── diagnostics/       # Runtime diagnostics
│   ├── model/             # Domain models
│   └── network/           # OkHttp & audio tag / ReplayGain parsers
├── design/                # Compose UI components, Liquid Glass, icons & theme
├── feature/               # home / library / player / playlist / search / settings / shell
├── playback/              # Media3 service, PlaybackConnection, Loudness/Cache
└── provider/              # Unified contracts, NetEase, Bilibili, QQ, Migu, Kuwo, Lyrics
```

---

## 🚀 Building & Testing

### Requirements
- **JDK:** 17 or newer
- **Android SDK:** `compileSdk` / `targetSdk` 37, `minSdk` 26

### Commands

```bash
git clone https://github.com/w0nderful666/AeMusic.git
cd AeMusic

# Android unit tests & strict Lint (warnings treated as errors)
./gradlew testDebugUnitTest lintDebug

# Android APKs
./gradlew assembleDebug
./gradlew assembleInternal
```

Typical Android build outputs:
- Debug APK: `app/build/outputs/apk/debug/AeMusic-v0.3.3-debug.apk`
- R8 Internal APK: `app/build/outputs/apk/internal/AeMusic-v0.3.3-internal.apk`

### GitHub Actions CI
Every push to `main`, pull request targeting `main`, or manual dispatch runs:
- **`verify`**: Android `testDebugUnitTest` and `lintDebug`
- **`build`**: `assembleDebug` and `assembleInternal` (R8 + resource shrinking with debug signing)

> [!NOTE]
> No private production keystore is stored in this repository. Anyone publishing a production release must supply and safeguard their own release signing key outside version control.

---

## 🤝 Contributing & Security

Issues and pull requests are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) before adding or modifying providers or version metadata, and review [SECURITY.md](SECURITY.md) before reporting security findings (never share real cookies, passwords, or private tokens in public issues).

---

## ⚠️ Legal Disclaimer

Please read [DISCLAIMER.md](DISCLAIMER.md) before building, using, modifying, or distributing AeMusic:
1. AeMusic is an independent open-source project unaffiliated with NetEase, Bilibili, Tencent/QQ Music, Migu, Kuwo, or other third-party platforms.
2. Audio, video, lyrics, artwork, trademarks, and account entitlements remain the property of their respective rights holders.
3. Maintainers do not operate a media proxy or redistribution backend.
4. Compatibility providers rely on public/client endpoints that may change or cease working.
5. Rights holders may contact maintainers through repository channels for review of any specific material.

---

## 📄 License

AeMusic-owned source code is licensed under the [Apache License 2.0](LICENSE). Apache-2.0 grants no license to third-party media, APIs, trademarks, or services.
