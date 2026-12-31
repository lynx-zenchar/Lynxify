# Lynxify for Android

A Kotlin and Jetpack Compose client for Navidrome. Requires Android 8.0 or later (API 26). The app uses Compose Unstyled 2.6.0 for buttons and seeking, custom Foundation fields, AndroidX Palette for cover colors and Material 3 for layout, sheets and dialogs. Playback and networking use Media3, OkHttp and Coil. It needs no separate backend.

## Build and install

This workstation already has OpenJDK 25, Android SDK platform 36, Build Tools 36.0.0 and platform-tools. Gradle 9.5.0 is included via the wrapper. The first build on a different computer needs internet access to resolve dependencies. Point local.properties at that machine's SDK (for example, sdk.dir=/home/zencharus/Android/Sdk) or set ANDROID_HOME.

```bash
cd /home/zencharus/documents/programming/Kotlin/dev2
./gradlew assembleDebug
```

The installable debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. To install, copy it to the phone and open it, or enable USB debugging, authorize this computer and run the following.

```bash
~/Android/Sdk/platform-tools/adb devices
./gradlew installDebug
```

To run local tests and Android lint, use `./gradlew testDebugUnitTest lintDebug`. See `app/build/reports/tests/testDebugUnitTest/index.html` and `app/build/reports/lint-results-debug.html`. The unit tests simulate server responses. They don't require a Navidrome instance.

For publication, configure a private release signing key in Android Studio using Generate Signed Bundle / APK. The debug build is for testing only.

## Connect

Enter the final HTTP or HTTPS server root including any reverse proxy prefix, for example `https://music.example.org/navidrome`. Omit /rest and /app. For HTTP, enter an address such as `http://192.168.1.20:4533` and use your username and password. HTTP traffic is unencrypted. Only use it on a trusted network. HTTPS certificates must be trusted by Android. Redirect-based logins are unsupported.

Use your Navidrome username and password or select the optional API key mode for HTTPS servers. Lynxify stores the account encrypted with Android Keystore. Log out is in the avatar drawer. Signing out removes the active profile, downloads, queue and local history after confirmation. Use Sync & servers to switch accounts without deleting them. Cache files can remain until eviction or clearing the app cache in Android settings.

## Lynxify 0.5

Open an artist to see Top Songs above Discography. Unplayed tracks stay hidden. Tap **Show all** to see up to ten tracks.

Tap a search result or individual library song to start continuous play. Albums and playlists play through their remaining tracks first. Open **Queue → ∞ Autoplay** to refresh or remove suggestions. Add a song manually to play it first. Turn off shuffle and repeat for autoplay.

Open **Avatar → Autoplay & Discovery** to adjust discovery, spacing, feedback and offline recommendations. Lynxify ranks metadata locally. The initial scan needs a connection to Navidrome unless using downloads. No extra Docker setup is needed.

### Optional audio similarity

With Tailscale connected, open **Avatar → Autoplay & Discovery → Audio similarity**. Check that `http://100.93.6.100:8765` is your trusted engine or enter a trusted HTTPS origin. Tap **Enable audio similarity**. This choice is per account and off by default. The app sends the Navidrome username and password to the engine for a session, then sends up to 50 recent song IDs. API-key profiles use local recommendations. Disable the feature in the same panel to stop new requests.

Autoplay requests rankings in parallel with library discovery. A missing history track triggers one retry using only the current song. The entire engine request has a five-second budget. Valid matches get priority within the existing spacing, exclusion and exploration rules. Local metadata fills gaps. For offline playback the app uses available downloads when enabled.

To check playback, start an analyzed song with repeat and shuffle off and no manual songs left. Inspect the automatic tail, add a manual song and confirm it plays first. Repeat with the engine unreachable, then offline with downloads. Verify that repeat or shuffle removes only the automatic tail.

### Personalized learning

After enabling audio similarity, turn on **Personalized learning** for this account to share new manual selections, replays, completions and enabled skips with the engine. The app buffers up to 250 events offline and retries while the playback service runs. Turning off learning discards unsent events and stops using the stored profile here. Favorites, ratings and local metadata remain available.

**Erase server listening history** removes this account’s stored engine events on confirmation. Disable learning on other devices first to avoid uploads from their offline queues. The separate local reset clears device feedback. Neither action edits Navidrome favorites.

## Lynxify 0.4

The existing Android application ID `music.grove` and Keystore alias are retained for upgrades from Grove. Install over the existing app with the same signing key. The launcher displays Lynxify.

- Tap the top-left avatar to slide the screen aside. Choose a photo or reset it to the server avatar or initials. Playback contains the stream limit, crossfade and play reporting. Sync & servers contains account switching, catalog sync and queue transfers. Review the destination before uploading or restoring a queue.
- Tap the mini player to open Now Playing. Pull down slowly on the artwork to preview the transition, then release. A short pull springs back. A longer pull or fast downward flick collapses the card. Tap the artist name to see their releases in original release order.
- Start a track before opening Equalizer. Turn on audio effects, then drag individual bands, use a preset or save your own. Flat resets the bands and gains. Check the sound on your actual headphones at a low volume when increasing gain.
- Global search ranks exact names and titles first, with category pills and typo matching. Your Library filters within each pill and clears the query when you change category. For complete results allow the initial metadata scan to finish.
- Open the track menu for an individual download, or use the download arrow on an album or playlist. Library → Downloads shows storage and pending work. Sync catalog saves metadata separately from audio. Downloads need server permission and can use mobile data.
- The playlist header has rename and delete controls. Use the track menu to move songs.
- Android Auto uses the active account. Sign in on the phone first.

## Device verification

1. Check artwork and open an artist, album and track. Try Load more in Songs. Search for an artist with punctuation.
2. Star and unstar a test track. Create a test playlist from the track menu, add another track and remove it. Verify changes in the Navidrome web client.
3. Tap an album track to play from that position. Tap the mini player to expand it. Swipe the large cover left and right to change tracks and down to collapse. Check the mini player progress and background colors. Try seek, shuffle, repeat, queue jumps, moves and removals.
4. Switch apps and lock the phone. Verify continued playback, notification and lock-screen controls. Check behavior on headphone disconnection.
5. Play consecutive tracks from a continuous album in order with shuffle off. Check for gaps on the target codec and device. Compare original streams with any server transcoding enabled.
6. Open Lyrics on a track with synchronized lyrics. Verify highlighting, scrolling and line seeking. Check the fallback on a track without lyrics.
7. Replay a track and check cache reuse via server access logs. Avoid sharing logs containing credential query parameters.

See [FEATURES.md](FEATURES.md) for coverage and remaining work.

8. Download a test album, wait for the pending count to reach zero, enable airplane mode and restart Lynxify. Play and seek from Downloads. Remove a track, reconnect and retry a failed transfer.
9. Set crossfade to four seconds, disable shuffle and listen across two tracks. Pause and skip during overlap. Switch crossfade off and compare. Rotate the phone and verify the controls stay accessible.
10. Switch accounts and back. Confirm the correct queue and downloads appear. With a test account, upload and restore a queue, and verify reporting after the play threshold.
11. Check the Android Auto browser, voice search, steering-wheel controls and downloaded playback while parked or using a desktop head unit.

## Browser preview on Linux

Run these commands from the project directory. The preview uses the Docker Android 14 emulator, Docker with access to /dev/kvm, and a localhost-only noVNC port. It installs the native APK into a dedicated container named lynxify-android. No physical phone is used. The initial Docker image download is about 3.2 GB.

```bash
./tools/android-preview demo
```

Open http://127.0.0.1:6080/ in a browser on the Docker host. From another computer, use an SSH tunnel such as `ssh -N -L 6080:127.0.0.1:6080 zencharus@lynxblue` and open the same URL on that computer. Keep the preview port private. The browser controls an Android device, so anyone with access to the viewer could operate the app.

For a silent local playback test use `http://10.0.2.2:4533` with username and password both set to `demo`. The fixture uses a generated silent WAV, sample metadata and the app logo. It does not validate credentials, simulate playlist edits or provide an audible music test. The emulator's 10.0.2.2 address reaches the container loopback interface. To use a real server, enter a server address reachable from the emulator. Use a test account since the emulator persists data in the container.

- `./tools/android-preview start` builds the current code, installs it in the emulator and opens Lynxify.
- `./tools/android-preview install` installs an already-built debug APK.
- `./tools/android-preview logs` prints the emulator crash buffer.
- `./tools/android-preview adb shell am force-stop music.grove` stops the app without clearing saved data.
- `./tools/android-preview stop` stops the emulator and browser viewer. Use demo again to restart the sample server.

### Playback regression test

With the emulator on the demo account or a fresh sign-in screen, run `python3 tools/preview-smoke.py`. This targets only the dedicated Docker emulator. It force-stops Lynxify, starts Test album, reopens the app and resumes the saved queue. Avoid running it on an emulator signed into your own library. Use the timestamps in the crash log to distinguish prior builds.

Version 0.3.1 aligns the Compose animation and foundation compile dependencies with the packaged runtime versions. The previous build compiled against 1.7.0 and packaged 1.11.1. The first mini-player composition could throw NoSuchMethodError for sharedElement. Keep both classpaths aligned when updating Compose.
