# Dial 2.0.6.2

![Dial 2.0](https://raw.githubusercontent.com/shteeeb/Dial/main/docs/release-banners/dial-2.0.0.webp)

This update fixes the player when you turn your phone, the refresh rate, and other problems that you reported. It also adds lyrics files for downloads.

## Fixes
- **Turn the phone:** the full player now stays open when you turn the phone to landscape (issues #243 and #244).
- **Windows:** if you turned the phone while a window was open, the window could disappear and block all touches. It now comes back.
- **High Refresh Rate:** some phones refused the selected rate, and Dial then ran at 60 Hz or 120 Hz. Dial now measures the real rate while you scroll and keeps the fastest one that your phone permits (issue #233).
- Settings now shows the rate that Dial really runs at, for example "144 Hz is not available. Running at 120 Hz."
- **AI Mix:** when you turn AI Mix off, the song goes back to its normal volume (issue #245).
- **Player text:** the text is now easy to read when the cover is bright and the background is dark (issue #239).
- **Tab bar:** the selector no longer moves past the last tab when you drag it (issue #241).

## New
- **Lyrics files:** when you download a song, Dial saves its lyrics in a `.lrc` file beside the song. For music files on your phone, Dial reads a `.lrc` file that has the same name as the song (issue #237). Songs that you downloaded before this update do not get a lyrics file.
