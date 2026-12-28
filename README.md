> [!IMPORTANT]
> **This repository has been archived and superseded by [Vesper (`mountaincastle47/Vesper`)](https://github.com/mountaincastle47/Vesper).**
>
> All five platforms (Windows, LG webOS Standard & Direct Zero-P2P, Android TV, and Android Mobile) are now unified in a single monorepo with shared core logic and unified releases.
> Download the latest installers, IPKs, and APKs at **[Vesper Releases](https://github.com/mountaincastle47/Vesper/releases/latest)**.

<div align="center">
  <h1>Alder Mobile</h1>
  <p><b>Native, touch-first Stremio client for Android phones — built with Kotlin, Jetpack Compose (Material 3), and Media3, adapted from <a href="https://github.com/aradhyas8/Alder">Alder</a> for Android TV.</b></p>

  <p>
    <a href="https://github.com/mountaincastle47/Alder-Mobile/releases/latest">
      <img src="https://img.shields.io/github/v/release/mountaincastle47/Alder-Mobile?label=Download%20APK&style=for-the-badge&color=44cc11" alt="Download Latest Release" />
    </a>
    <img src="https://img.shields.io/badge/Platform-Android%206.0%2B-0078d4?style=for-the-badge" alt="Android 6.0+" />
    <a href="LICENSE">
      <img src="https://img.shields.io/badge/License-GPL--3.0-blue?style=for-the-badge" alt="GPL-3.0 License" />
    </a>
  </p>

  <p>
    <a href="https://buymeacoffee.com/fdjs3tizpw">
      <img src="https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support-FFDD00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=black" alt="Buy Me a Coffee" />
    </a>
  </p>
</div>

---

Alder Mobile brings the clean architecture, smart stream resolution, and playback engine of [Alder](https://github.com/aradhyas8/Alder) to Android phones in a native Jetpack Compose Material 3 interface. Your Stremio account, add-ons, library, and watch progress stay in sync across your devices.

## Features

- **Touch-First Material 3 UI**: Bottom navigation (`Home`, `Library`, `Search`, `Settings`), horizontal catalog carousels, adaptive poster grids, optional **OLED Pure Black** theme, toggleable **Featured Hero Banner**, **All / Films / Series** search filters, in-series episode search, and modal bottom sheets for stream and track selection.
- **Smart Stream Resolution & Fallback**: Automatically ranks sources by device capabilities (HEVC, AV1, Dolby Vision, HDR10), release preferences, and audio language, with optional **Disable P2P / Torrent Streaming** and automatic fallback if a stream fails.
- **Built-in Media3 Player**:
  - **Touch Gestures**: Tap to toggle HUD, double-tap left/right to seek ±10s, vertical swipe on left/right for brightness/volume, screen lock toggle, and aspect ratio cycling (`Fit`, `Zoom`, `Stretch`).
  - **Picture-in-Picture (PiP)**: Full PiP support on Android 8.0+ via the top bar button or leaving the app during playback.
  - **Audio & Subtitles**: Embedded and Stremio add-on subtitles, live **Subtitle Position** (`Bottom`, `Default`, `Raised`, `Middle`, `Top`), playback speed control, Dialogue Boost (`DialogueAudioProcessor`), and Jellyfin FFmpeg software audio decoding (DTS / TrueHD).
  - **Skip Intro / Recap / Credits**: Automatic timeline markers via [IntroDB](https://introdb.app), optional **Auto-Skip**, and a **+85s** quick-skip button for unregistered openings.
  - **P2P & External Players**: Integrated [Nuvio Engine](https://github.com/NuvioMedia/nuvio-engine) torrent streaming (Android 7.0+) and optional handoff to external video players (VLC, MX Player, Just Player, mpv) with resume sync.
- **Multi-Profile & PIN Lock**: Up to 5 local profiles, each backed by its own Stremio account, with optional 4-digit PIN protection and household stream add-on sharing.
- **English & Korean (`한국어`)**: Full English and Korean localization with instant in-app language switching (`System Default`, `English`, `한국어`) powered by `AppCompatDelegate.setApplicationLocales`.

## Requirements

- Android phone running **Android 6.0 (API 23)+** (P2P torrent playback requires **Android 7.0 / API 24+**)
- A [Stremio](https://web.stremio.com) account with your preferred catalog and stream add-ons

## Installation

1. Download `app-release.apk` from the **[latest release](https://github.com/mountaincastle47/Alder-Mobile/releases/latest)** on your Android phone.
2. Tap the downloaded APK to install (allow installing from your browser/files app if prompted), or install via `adb`:
   ```sh
   adb install -r app-release.apk
   ```
3. Open **Alder**, create a profile, and sign in with Stremio directly in your phone's browser or via QR code.

## Building from Source

```sh
git clone https://github.com/mountaincastle47/Alder-Mobile.git
cd Alder-Mobile
./gradlew assembleDebug
```

For a release build signed with the debug key:

```sh
./gradlew assembleRelease -PdebugKey
```

Outputs are written to `app/build/outputs/apk/debug/` and `app/build/outputs/apk/release/`.

## Privacy

Alder Mobile has no analytics, no ads, and no backend of its own. It communicates directly with Stremio's API, your installed add-ons, image/metadata hosts (MetaHub, TMDB, MDBList if configured), and [IntroDB](https://introdb.app) for intro timestamps. Profiles and PINs are stored locally on your device.

## Support

If you find Alder Mobile useful, you can support development here:

[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-FFDD00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/fdjs3tizpw)

## Credits & License

Alder Mobile is built upon and credits the original **[Alder](https://github.com/aradhyas8/Alder)** Android TV project by [@aradhyas8](https://github.com/aradhyas8) (licensed under **GPL-3.0**). All core Stremio API/add-on clients, profile & PIN storage, library sync, stream ranking, and playback infrastructure originate from `aradhyas8/Alder`.

Upstream open-source projects credited by Alder:
- [Alder](https://github.com/aradhyas8/Alder) (GPL-3.0) — original Android TV client & core Stremio/playback architecture
- [NuvioTV](https://github.com/tapframe/NuvioTV) (GPL-3.0) — player setup, profiles, skip intro patterns
- [Nuvio Engine](https://github.com/NuvioMedia/nuvio-engine) — Android torrent streaming engine
- [Jellyfin Media3 FFmpeg Decoder](https://github.com/jellyfin/jellyfin-androidx-media) — software audio decoding
- [Just Player](https://github.com/moneytoo/Player) (Unlicense) — subtitle styling & external player patterns

Licensed under the [GNU General Public License v3.0](LICENSE).
