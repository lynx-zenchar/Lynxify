# Lynxify 0.5 feature notes

## Implemented

- Login over HTTP or HTTPS with username and password (token and salt), or API key over HTTPS. Encrypted profiles with account switching.
- Album, artist and song browsing, artwork and debounced search. Albums and songs load in pages of 80. Album and playlist selections preserve the ordered queue. Individual search and library selections start a single song.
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

## Added in 0.4

- Interactive Now Playing card. The cover and track information follow the drag toward the mini player. A 45% pull or a downward fling above 700 dp/s dismisses it. Queue and lyrics scrolling remain independent. Artist names in the full-screen player and album header open the artist page. Tapping the artist name in a song row plays the song, including in search results.
- Profile drawer with device photo override, server avatar and initials fallback. Includes playback, EQ, download management and an unmetered transfer option, an Android Auto downloads-only menu, server and sync management, history, version and sign-out.
- Android audio-session equalizer on each playback deck. Hardware and Android audio effects determine the available frequencies, bass boost and loudness controls. Includes vertical bands, preamp, reset, built-in curves and named presets saved per account.
- Eight Home shortcuts. Favorites and Playlists are fixed. Six other positions rank recent play sources by frequency and recency, then use server recommendations and navigation links. Playlist context starts accumulating with this version.
- Normalized, accent-insensitive global and in-category searches. Artist, song and album exact matches outrank partial and typo matches. A server query is supplemented by metadata fetched in pages for local ranking. The first scan may take time on large libraries.
- Artist albums sort by original release date, falling back to release date and year. Unknown dates are last. Library sorting includes alphabetical, date added, play recency, play count and release date. Ordering depends on the available metadata and local plays.

## Added in 0.5

- Artist Top Songs appears above Discography when a current library track has a positive server play count or a qualifying local listen. Ranking blends personal and optional server popularity ranks. The first five are visible, with up to ten available. Selecting a row starts there in the ranked list.
- Continuous play adds up to five suggested songs once the last explicit track becomes current. The playback service recalculates from actual transitions. An explicit addition takes priority. Repeat or shuffle suspends recommendations. A pool with only one distinct recording cannot continue without repeating it immediately.
- MetadataProvider implements RecommendationProvider. The newest three tracks contribute 50%, 30% and 20%, normalized for short histories. Genre overlap, artist genre profiles, BPM, year, artist identity, feedback and ratings contribute when available. Missing metadata limits similarity. The default exploration rate is 15% among the top 20 candidates.
- Defaults avoid the previous 50 recordings, three artists and five albums. Small pools relax spacing, then reuse least recently heard recordings. Skip and listening feedback stays on this device. Resetting feedback preserves qualified listening history and server play counts.
- The in-memory catalog refreshes on demand after ten minutes. Offline suggestions use downloaded files. First playback can require a full metadata scan before Next becomes available.

## Future work

- Optional Docker audio analysis and a hybrid recommendation provider. No audio analysis service is required for 0.5.
- Evaluate recommendation quality against a real library, including sparsely tagged releases, collaborations and duplicate editions.

## Remaining validation

Test on a phone with a real server and Android Auto. Vehicle compatibility, audio focus during overlap, OEM battery policies, Bluetooth, gapless audio, large libraries, server transcoding, download permissions and other Subsonic implementations have not been verified on hardware. See README.md.
