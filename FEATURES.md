# Lynxify 0.3 feature notes

## Implemented

- Login over HTTP or HTTPS with username and password (token and salt), or API key over HTTPS. Encrypted profiles with account switching.
- Album, artist and song browsing, artwork and debounced search. Albums and songs load in pages of 80. Starting playback queues the songs currently loaded.
- Streaming with Media3 ExoPlayer, audio focus, headphone disconnect handling, background service and Android media session controls.
- Mini player, full player, seek, previous, next, shuffle and repeat. Add, jump to, move and remove queue items. The device queue and position persist per account.
- Server favorites for tracks, albums and artists. Browse and create playlists, add songs and remove entries by index.
- Automatic 512 MiB least-recently-used audio cache. Artwork caching via Coil.
- Server-provided synchronized lyrics with line highlighting, automatic scrolling, tap to seek and plain text fallback.
- Gapless-capable playback using one ExoPlayer playlist. Results depend on codec padding metadata, device support, server transcoding and buffering. No sample-accurate verification yet.
- Custom Compose Unstyled controls, search tiles, home shortcuts, artwork-derived colors, mini-player progress and sliding player. Swipe left or right on the large cover to change tracks or down to collapse.

## Added in 0.3

- Original audio downloads for songs, albums and playlists. WorkManager queues each file. Downloads remain in private app storage outside the stream cache and take precedence over streaming. The Downloads screen shows size, pending count, cancellation and retries. Remove a file from its track menu.
- SQLite metadata pages, manual catalog sync and offline search. Sync fetches songs, album and artist lists, favorites and playlist names. Album and playlist details are cached as opened. Sync does not download audio, lyrics or artwork for the whole catalog.
- Android Auto MediaLibraryService with voice search and browsing for Downloads, Favorites, Playlists, Recent and Albums. Android Auto renders the vehicle interface. The Albums category currently exposes up to 500 entries.
- Optional 2, 4, 6 or 8 second overlap using two ExoPlayer instances. Disabled by default. Shuffle, repeat-one, short tracks and a next track that cannot buffer in time use regular playback.
- Shared artwork animation and side-by-side player on wide screens.
- Playlist rename, delete and move up or down. Reordering checks server order before rewriting the playlist. Manual server queue upload and restore with confirmation. The classic Subsonic queue uses a track ID, so restoring a repeated song selects its first occurrence.
- Library history lists distinct songs in most-recent order. Optional scrobbling reports after half the song or four minutes of playback, whichever comes first. Failed reports are not retried offline.
- Stream bitrate limits for newly queued items, encrypted account switching, and plain lyrics fallback for older servers.

## Remaining validation

Test on a phone with a real server and Android Auto. Vehicle compatibility, audio focus during overlap, OEM battery policies, Bluetooth, gapless audio, large libraries, server transcoding, download permissions and other Subsonic implementations have not been verified on hardware. See README.md.
