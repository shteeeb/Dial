<div align="center">

<img src="docs/banner.jpg" width="100%" alt="Dial" />

### Your music is calling

[![Latest release](https://img.shields.io/github/v/release/shteeeb/Dial?style=for-the-badge&labelColor=0d1117&color=f1264b)](https://github.com/shteeeb/Dial/releases)
[![License](https://img.shields.io/github/license/shteeeb/Dial?style=for-the-badge&labelColor=0d1117)](LICENSE)

[**Website**](https://shteeeb.github.io/Dial/) Â· [**Screenshots**](#screenshots) Â· [**Features**](#features) Â· [**Install**](#install-and-updates) Â· [**Credits**](#credits)

</div>

> [!NOTE]
> This is a fork of [BitChord](https://github.com/kushagrasinghx/BitChord) by [kushagrasinghx](https://github.com/kushagrasinghx). Everything BitChord does (Hi-Res audio, crossfade, word-synced lyrics, Spotify, scrobbling and the rest) is still here. This page covers what the fork adds or changes. For the full upstream feature list, see the [original README](https://github.com/kushagrasinghx/BitChord#features).

> [!IMPORTANT]
> Not affiliated with, endorsed by, or connected to YouTube or Google in any way. Use it at your own discretion.

---

## Screenshots

<div align="center">

<img src="docs/screenshots/01-overview.jpg?v=2" width="100%" alt="Dial 2.0.0 overview: Main Dial, Playlist, Album, and Artist screens" />

<table>
  <tr>
    <td width="50%"><img src="docs/screenshots/02-quick-themes.jpg?v=2" width="100%" alt="Quick Themes: Default, Apple, and Google presets" /></td>
    <td width="50%"><img src="docs/screenshots/03-light-dark-vibrant.jpg?v=2" width="100%" alt="Light, Dark, and Vibrant themes" /></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screenshots/04-glass-frost-solid.jpg?v=2" width="100%" alt="Surfaces: Liquid Glass, Frost, and Solid with Glass Settings" /></td>
    <td width="50%"><img src="docs/screenshots/05-player-themes.jpg?v=2" width="100%" alt="Player themes: Apple Music, Material You, and YT Music" /></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screenshots/06-audio-effects.jpg?v=2" width="100%" alt="Real-time Audio Effects: Speed, Pitch Shift, Reverb, Muffle, and 8D" /></td>
    <td width="50%"><img src="docs/screenshots/07-podcasts-and-rss.jpg?v=2" width="100%" alt="Podcasts and RSS: dedicated Podcasts tab and Now Playing video" /></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screenshots/08-home-screen-widget.jpg?v=2" width="100%" alt="Home screen widgets: 2x2 and 4x2 album art widgets with corner logo" /></td>
    <td width="50%"><img src="docs/screenshots/09-tablet-foldable-layout.jpg?v=2" width="100%" alt="Tablet and foldable split view: Speed Dials and Artist pages beside the docked player" /></td>
  </tr>
</table>

<img src="docs/screenshots/10-and-more.jpg?v=2" width="100%" alt="And more in Dial 2.0.0: YouTube comments, App Sync, Plex, mood badges, per-word lyrics, local file matching, manual accents, and artist blocking" />

</div>

---

## Features

### Home
- **Speed dial.** Your pinned songs, albums, playlists and artists in a grid, the first thing you see. Hold a tile to move it or open its menu.
- **Home mood badges.** One-tap Workout, Energize, Feel good, Relax and Autoplay mixes right above your dials.
- **Mixes Dial & Artist dial.** Swipe to your mixes from Spotify and YouTube Music, or your most-played artists.
- **I'm Feeling Lucky.** A die that starts a radio from something you've liked or played lately.
- **For You.** New releases, recents and recommendations below the dials.

### Library, Sources & Sync
- **One library.** Stream from YouTube Music, **Plex**, uploads, device files, downloads and Spotify together.
- **Podcasts & RSS.** Follow YouTube shows or import any RSS feed in a dedicated Podcasts tab you can show or hide anytime.
- **Local file matching & song details.** Match local files seamlessly alongside streams, or compare and fix title, artist, album and cover art.
- **App Sync.** Sync your settings and history over Google Drive, WebDAV, or local network.

### Player & Audio
- **Player themes.** Choose between **Apple Music**, **YT Music**, and **Material You** Now Playing layouts, with colours that follow the song.
- **Real-time audio effects.** Hold Play anytime to adjust speed, pitch shift, reverb, muffle low-pass filter, and 8D spatial panning â€” saved per song or locked across your queue.
- **Per-word lyrics, Canvas & comments.** Synced word-by-word lyrics, Spotify Canvas artwork, and live YouTube comments directly inside the player.
- **Tablet & foldable split view.** Dedicated landscape layout with Speed Dials and browse pages on the left and the docked player on the right.

### Customize & Widgets
- **Quick Themes.** Switch between **Default**, **Apple**, and **Google** presets in one tap.
- **Theme and surfaces.** Light, Dark, or Vibrant palettes in **Liquid Glass**, **Frost**, or **Solid**, with live transparency, blur, saturation, and tint controls plus manual accent colours.
- **Home screen widgets.** Adaptive 2Ã—2 and 4Ã—2 full-bleed album art widgets with Dial's corner mark, customizable controls, icon-to-cover mode, and direct-to-player launch.
- **Dials, icons & navigation.** Customize grid size, tile styles, app icons, progress bar styles, navigation tabs, and block unwanted artists from mixes and autoplay.

And more, on top of everything BitChord already does.

---

## Install and updates

Download the latest APK from the [Releases](https://github.com/shteeeb/Dial/releases) page. Each release has four APK files:

- **arm64-v8a.** For most phones. Try this file first.
- **armeabi-v7a.** For phones with a 32-bit system. Many Android Go phones are in this group. Use this file if the first file does not install.
- **x86_64.** For emulators and for devices with an x86 processor.
- **universal.** This file installs on all devices. It is the largest file. Use it if you do not know which file to select.

Before you install, you must permit "Install unknown apps" for the app that you use to download the file.

The app installs as **Dial**, a separate app from the official BitChord, so the two can sit side by side and neither touches the other's data. You'll need to sign in again the first time.

Each release is signed with the same key, so a new version installs over the old one and keeps your sign-in and settings. The app also checks this repository for updates when it launches, and Settings â€º Miscellaneous â€º Check for updates asks on demand.

To build it yourself, see [CONTRIBUTING.md](CONTRIBUTING.md).

---

## Credits

This project exists because of [BitChord](https://github.com/kushagrasinghx/BitChord) and its contributors. The lyrics providers, audio sources and everything else it builds on are credited in the [upstream README](https://github.com/kushagrasinghx/BitChord#features). The uploaded-songs fix draws on how [Metrolist](https://github.com/MetrolistGroup/Metrolist) and its InnerTube library handle uploads.

If you like BitChord, consider [supporting its author](https://github.com/kushagrasinghx/BitChord#support).

## Disclaimer

BitChord is an independent, community-driven third-party audio player and client. It is **not** associated with Google LLC, YouTube Music, Deezer, Telegram, or any of their parent companies. It does not host, upload, or store copyrighted music files, and it is provided for personal, educational and fair-use purposes. You are responsible for ensuring your use follows your local copyright laws and the YouTube Terms of Service.

## License & Attribution

Licensed under the **GNU General Public License v3.0**. See [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md).

If you fork Dial or reuse its code, you must:
1. Release your derivative work under **GPL-3.0** and make source code available.
2. Keep existing copyright notices, [LICENSE](LICENSE), and [NOTICE.md](NOTICE.md) intact.
3. Preserve attribution to **Dial** (`https://github.com/shteeeb/Dial`) in your repository and in your app's Appropriate Legal Notices UI.
4. Use a distinct app name and icon so your fork is clearly distinguished from Dial.

---

<div align="center">

<a href="https://www.paypal.com/donate/?hosted_button_id=QA4XFTMJH98NU"><img src="docs/support-dial.png" width="460" alt="Support Dial: donate with PayPal" /></a>

<sub>Dial and all of its features are free. Donations are optional and unlock nothing.</sub>

</div>
