# Lynxify Android icon asset kit

## Design
The brand green is #1ED860, sampled from the supplied source. Three centered black
rounded bars retain the original ascending rhythm. Their lengths and spacing were
adjusted slightly for the adaptive icon safe area. The launcher background runs to
the edges; the platform supplies the mask, rather than rounding the image itself.

## Install launcher icons (native Android)
1. Merge the contents of app/src/main/res/ into your app module's res/ directory.
   Replace existing ic_launcher and ic_launcher_round assets only if you intend
   to replace your current app logo. Remove conflicting launcher assets of the
   same resource name and configuration (e.g. existing WebP files).
2. In the application element of AndroidManifest.xml, set:

       android:icon="@mipmap/ic_launcher"
       android:roundIcon="@mipmap/ic_launcher_round"

3. Compile using SDK 33 or later (use your project's current SDK). The v26
   XML supplies Android 8+ adaptive icon layers; v33 adds the themed/monochrome
   icon. The supplied density PNGs provide pre-API 26 compatibility.

## Optional startup splash (Android 12+ and AndroidX compatibility)
If you only need the system-default splash, no extra customization is required:
Android uses the launcher icon by default.

For a customized splash using the supplied separate 240 dp foreground vector
and green icon background:
1. Add the current compatible stable AndroidX dependency
   androidx.core:core-splashscreen to your Android app, using your version catalog
   or dependency declarations.
2. Merge integration/splash_theme_example.xml into your res/values/themes.xml.
   Change @style/Theme.Lynxify to your existing normal application theme.
3. Set android:theme="@style/Theme.Lynxify.Starting" on the launch activity in
   AndroidManifest.xml (or use it as the application theme, as appropriate).
4. Call installSplashScreen() before super.onCreate() in that activity:

       import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

       override fun onCreate(savedInstanceState: Bundle?) {
           installSplashScreen()
           super.onCreate(savedInstanceState)
           // Continue normal setup, such as setContent { ... }
       }

The splash theme uses a white daytime window and #121212 at night; change these
color resources to match the app. The green icon background stays consistent.
Do not add a second custom splash activity, as it may duplicate the system splash.

## Google Play
Upload artwork/lynxify_play_store.png as the 512 x 512 full-square store icon.
It is a separate listing asset, not an Android launcher drawable. Editable SVGs
are supplied for future brand modifications.

## Dimensions and verification
- Adaptive layers: 108 x 108 dp; the central mark measures 48 x 50 dp.
- The entire mark lies inside a central 66 dp diameter circle.
- Splash vector: 240 x 240 dp with background, mark within 160 dp diameter.
- Foreground and monochrome layers use transparent vector surroundings.
- The Play icon is a 512 x 512 sRGB RGBA PNG, without a pre-applied mask or shadow.

The XML and raster assets were generated and checked locally. This kit is not
compiled against your app, nor tested on a physical Android device. Confirm
launcher masks and splash behavior in Android Studio or on your device.

Official specifications:
https://developer.android.com/develop/ui/compose/system/icon_design_adaptive
https://developer.android.com/develop/ui/views/launch/splash-screen
https://developer.android.com/distribute/google-play/resources/icon-design-specifications
