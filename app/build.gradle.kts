plugins {
    id("com.android.application") version "9.3.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20"
}
if (providers.gradleProperty("isolatedPreview").isPresent) {
    layout.buildDirectory.set(layout.projectDirectory.dir("build/isolated"))
}
android {
    namespace = "music.grove"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        targetSdk = 36
        versionCode = 7
        versionName = "0.5"
        manifestPlaceholders["appLabel"] = "Lynxify"
        if (providers.gradleProperty("isolatedPreview").isPresent) {
            applicationId = "music.grove.preview"
            manifestPlaceholders["appLabel"] = "Lynxify Preview"
        }
    }
    buildFeatures { compose = true }
}
dependencies {
    // Unstyled pulls these versions at runtime. Compile against the same shared-element API.
    implementation("androidx.compose.animation:animation:1.11.1")
    implementation("androidx.compose.foundation:foundation:1.11.1")
    implementation("androidx.work:work-runtime-ktx:2.10.3")
    implementation("com.google.guava:guava:33.4.8-android")
    implementation("com.composables:composeunstyled-button:2.6.0")
    implementation("com.composables:composeunstyled-slider:2.6.0")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    testImplementation("org.json:json:20240303")
    testImplementation("junit:junit:4.13.2")
}
