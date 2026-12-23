# Dial 2.0.6

![Dial 2.0](https://raw.githubusercontent.com/shteeeb/Dial/main/docs/release-banners/dial-2.0.0.webp)

This update adds captions for podcasts and fixes problems with Spotify playlists, videos, and the player.

## New
- **Podcast captions:** When a YouTube podcast has captions, a Captions button is in the place of the Lyrics button (issue #234). Automatic captions have a label.
- **CC button:** The full-screen landscape video of a podcast has a CC button. It shows the captions as subtitles at the bottom of the video. It is off by default.
- **Spotify local files:** The sync page now lists the local files of a Spotify playlist. You can match each one to a YouTube Music song or to a file on your device.
- **Fix song match:** This replaces "Incorrect song version". You can pick a different song, or a file on your device, for all songs.

## Fixes
- You can now remove songs that have no match from a playlist, one at a time or all together.
- Dial now checks the length of the songs in a Spotify playlist when it looks for a match. A few songs that matched before can now show as not found.
- Animated covers no longer break when you change songs (issue #235).
- Video players now use much less memory.
- The cover no longer hides a podcast video when you make the player small.
- The profile photo stays when YouTube does not answer (issue #236).
- The "Download from" window on the player now uses the style of the player.
- The text in the Google theme no longer turns dark.
- Podcasts and podcast downloads no longer look for song lyrics.
- On tablets, the exit button of the full-screen video works, and the title is no longer below a button.
