# Dial 2.0.5

![Dial 2.0](https://raw.githubusercontent.com/shteeeb/Dial/main/docs/release-banners/dial-2.0.0.webp)

This update adds Dial Connect (Beta) and a new profile menu. It also fixes problems with headers, colors, and the player.

## New
- **One profile menu:** The profile menu is now one window. It opens on the old "..." page of the tab: Dials on Home, and the provider filter on Library. The left border is now even, and the corner radius agrees with the photo circle.
- **Pixelated Fonts (experimental):** There is a new switch in Settings > Advanced & Experimental. It is off by default. When it is on, Appearance shows the Pixel and Dial fonts.
- **Dial Connect (Beta):** Control other synced devices that run Dial. You can find it in the Cloud Sync settings.
  - Dial Connect needs Google Drive or WebDAV sync.
  - The devices must be on the same Wi-Fi network.
  - Turn on Dial Connect, then sync each device one time.

## Fixes
- The Playlists header now has a back button.
- A FLAC song now shows the lossless bitrate (issue #213).
- The pinned header in Settings now goes fully to the top in one motion. It does not bounce.
- The progress bar, the selected tab, the Home accent, and the refresh animation now use the color of the page. They do not turn dark. The Google theme keeps the color of the song.
- The header picture now grows a little when you hit the top or pull to refresh.
- The player no longer goes through a grey color when you make it small.

## Removed
- **Monochrome:** Dial no longer has the Monochrome source or the Monochrome account.
