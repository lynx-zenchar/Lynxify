# Lynxify for Android

I got tired of Spotify, basically (especially after they put videos in the UI) ... But I still like their old UI. 

Lynxify is a native Android music player for your Navidrome library. It uses Navidrome’s Subsonic API to browse artists and albums, search for songs, and stream music. You can download tracks for offline playback. When your queue runs out, autoplay can suggest more songs. Lynxify ranks them on your device using your listening history and song metadata such as genre, tempo, and release year.

<p align="center">
  <img width="32%" src="https://github.com/user-attachments/assets/00f79c02-2a02-4947-88bd-cf31e0f3f2f1" />
  <img width="32%" src="https://github.com/user-attachments/assets/34b92965-794e-4a73-93fe-d6cfcd83a2e8" />
  <img width="32%" src="https://github.com/user-attachments/assets/6979b38d-d305-4718-b098-42c37ced2c37" />
</p>
## What you need

1. A server running Navidrome that your device can reach, and a valid account.
2. Playable audio files on that server that Navidrome has scanned into its library.
3. An Android device running Android 8.0 (API 26) or later. An iOS version is coming.

## Build and run the Android app

Install OpenJDK 25 and the Android SDK. In Android Studio’s SDK Manager, install Android SDK Platform 36, Android SDK Build-Tools 36.0.0, and Android SDK Platform-Tools (includes `adb`).

Set `ANDROID_HOME` to your SDK directory or add its path to `local.properties` in the project root. A Linux configuration might look like this.

```properties
sdk.dir=/home/your-name/Android/Sdk
```

Run the following command from the project root to build the debug APK.

```sh
./gradlew assembleDebug
```

The included Gradle 9.5.0 wrapper needs internet access on the first build. Gradle downloads the dependencies listed in `app/build.gradle.kts`, including Jetpack Compose for the Kotlin UI, Media3 ExoPlayer for playback, OkHttp for networking, and Coil for artwork.

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. Copy it to your device and open it to install, or enable USB debugging, connect the device, authorize your computer, and run the following command.

```sh
./gradlew installDebug
```

Open Lynxify and enter your Navidrome server URL, including any reverse proxy prefix, such as `https://music.example.org/navidrome`. Omit `/rest` and `/app`. Sign in with your username and password or, over HTTPS, an API key.

If you see `grove` as the directory name containing the source code, that's because that was the initial name of the app. 

## Connect to the Lynxify recommendation engine

The [Lynxify recommendation engine](https://github.com/lynx-zenchar/lynxify-recommendation-engine) lives in a separate repository. It uses an embedding-based hybrid similarity algorithm to recommend the next song. To use it, set up and host the engine on the same server as your Navidrome instance.

The engine is optional and disabled by default in the app. To connect, sign in with a username and password, then open **Avatar → Autoplay & Discovery → Audio similarity**. Enter your engine’s HTTPS address without a path, or connect to Tailscale if you use the preconfigured engine. Tap **Enable audio similarity**.

**Only enable an engine you trust.** Lynxify sends your Navidrome username and password to the engine to obtain a session token. It then sends up to 50 recent song IDs and uses the ranked matches for autoplay. **Personalized learning** optionally shares selections, replays, completions, and enabled skip events.

If the engine is unavailable or you sign in with an API key, autoplay uses on-device, metadata-based recommendations. When online, Lynxify can still fetch songs and metadata from Navidrome. Offline, it can suggest downloaded tracks.





