# Dial 2.0.4

![Dial 2.0](https://raw.githubusercontent.com/shteeeb/Dial/main/docs/release-banners/dial-2.0.0.webp)

This update makes Dial start faster. It adds playlist sync between music services. It also improves the Playlists page and the lyrics.

## New
- **Faster start:** The start animation now takes about half the time. Dial also keeps more data on the device and asks your accounts for less.
- **Saved on your device:** Dial keeps your lyrics and the songs of your pinned playlists. They show at once, also with no network.
- **Playlist sync:** Copy a playlist to a different service and keep the two playlists the same.
  - In the menu of a Spotify playlist, tap "Sync playlist to YouTube".
  - In the menu of a YouTube Music playlist, tap "Sync playlist". Then select Spotify, Plex, or Jellyfin.
  - When you change the YouTube Music playlist in Dial, Dial changes the copies too. Dial does not copy changes that you make in other apps.
  - A sync page shows the songs that Dial did not find. You can pick a song or a video for each one.
  - Playlist sync for Spotify uses an unofficial web method. Spotify can change it at any time, and then the sync can stop.
- **All your playlists in one page:** The Playlists page now shows playlists from YouTube Music, your device, Spotify, Plex, and Jellyfin. Use the new filter to see one service.
- **Pin Spotify playlists:** Hold a Spotify playlist and tap "Pin to playlists page". You can pin five Spotify playlists and five other playlists.
- **Shuffle:** The Shuffle button on the Playlists page now picks a random playlist and plays it.
- **Edit Playlist:** Change the order of the songs or remove songs, then tap Save. This works with your YouTube Music playlists and the playlists on your device.
- **Delete playlists:** You can now delete your Spotify playlists in Dial. When you delete a synced YouTube Music playlist, you can also delete its copies.
- **Timed lyrics from YouTube Music:** These lyrics now move line by line with the song. Some songs have no times and show as plain text.
- **Lyrics Style:** Choose Word Pop or Gradient. Word Pop is now the default. This setting replaces "Pop Active Word".
- **Quick settings tile:** Add the Dial tile to your quick settings panel. Tap it to open the player.
- **Glass settings:** Settings > Performance now has "Glass quality" and "Extra glass layers". Lower settings can make Dial run more smoothly. The default quality is now Medium.
- **Short messages:** The pop-up messages are now shorter. Each one has an icon.

## Fixes
- When Dial starts, the top cards of the Library now show at once.
- The player, the notification, and the widget now show the correct like state for all your liked songs.
- The Playlists page no longer shows podcast playlists.
- The Spotify "DJ" playlist no longer shows, because it did not open.
- The Library page no longer has a Spotify row. To see your Spotify playlists, use the filter on the Playlists page.
- Each playlist page now shows the source of the playlist, for example "Spotify Playlist".
- When you sign out, Dial now deletes the saved data of that account.

## Good to know
- If you remove a like on a different device, Dial can take one day to show it. Pull down to refresh at once.
