import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(keystorePropertiesFile.inputStream())
}

android {
    namespace = "com.runwear.app"
    compileSdk = 36

    signingConfigs {
        // Pinned debug keystore (~/workspace/.android-debug, survives VM replacements).
        // Without this, AGP auto-generates a debug key under the JVM user.home
        // (/root/.android), which is wiped on VM replacement -> new signing cert ->
        // every subsequent APK fails to update with "App not installed". Falls back
        // to AGP's default when the pinned keystore is absent (e.g. fresh clone).
        getByName("debug") {
            val pinned = rootProject.file("../../.android-debug/runwear-debug.keystore")
            if (pinned.exists()) {
                storeFile = pinned
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        create("release") {
            if (keystorePropertiesFile.exists()) {
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
                storeFile = file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
            }
        }
    }

    defaultConfig {
        applicationId = "com.runwear.wear"
        minSdk = 26
        targetSdk = 36
        // vc19 is the Wear polish release's slot (shipped as Wear
        // 1.2.5/vc10019 — one shared versionCode space), so the phone
        // line takes vc20 for its half of the 1.2.5 train.
        // GEN-5 Android release 2026-11-05 (RW-28): 1.2.21 / vc36.
        // GEN-6: 1.2.22 / vc37. FOLLOWING BUILD 2026-11-06: 1.2.23 / vc38.
        // F-0427: 1.2.42 / vc57 — the "Missing scrollbar" fix build
        // (Dec 16, 2026); phone code unchanged from 1.2.41, the bump
        // carries the fixed Wear vc10057 through the combined
        // submission.
        // 1.2.43 / vc58 — the Wear "Background not black" fix build
        // (Dec 19, 2026); phone code unchanged from 1.2.42, the bump
        // carries the fixed Wear vc10058 through the combined
        // submission (submission #12 was rejected on the Wear
        // background colour alone).
        versionCode = 58
        versionName = "1.2.43"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Bind the release signing config ONLY when the local
            // keystore.properties exists. In CI it never does, and an
            // empty-but-bound config makes :app:signReleaseBundle die
            // with an NPE on the null storeFile — bundle-release.yml
            // exists precisely to produce the UNSIGNED bundle there
            // and sign it locally with the pinned upload keystore.
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            // Robolectric render tests load the real manifest/resources.
            isIncludeAndroidResources = true
            all {
                // The app render suite outgrew one shared fork:
                // gate runs 42288802716 and 42292741750 died with
                // heap exhaustion inside :app:testDebugUnitTest
                // (widget renders first, then the whole executor),
                // losing the module's results entirely. Fork per
                // test class — the wear module's established
                // precedent for its render harness — so each class
                // gets a fresh sandbox and heap.
                it.forkEvery = 1
            }
        }
    }
}

dependencies {
    // Shared module
    implementation(project(":shared"))
    
    // Core Android
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    
    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    
    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    
    // Charts (Vico)
    implementation(libs.vico.compose)
    implementation(libs.vico.compose.m3)
    implementation(libs.vico.core)

    // Image Loading (Coil) - for hero images with crossfade
    implementation(libs.coil.compose)

    // Google Fonts
    implementation(libs.androidx.ui.text.google.fonts)

    // Glance (Android Widgets)
    implementation(libs.androidx.glance)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    // Widget last-good store (its own DataStore file in the app module)
    implementation(libs.datastore.preferences)

    // Widget refresh backstop (periodic, network-constrained, backoff)
    implementation(libs.androidx.work.runtime.ktx)

    // Play In-App Review (rating moment — no-ops on non-Play installs)
    implementation(libs.play.review)

    // RW-14 "Make it me": RevenueCat billing (adds the BILLING permission
    // via manifest merge — the unlock Play needs before subscriptions can
    // be created for this app), ML Kit face detection for the in-flow
    // reference-photo quality check, and Ktor for the personal-hero
    // backend's REST contract (auth + edge functions + storage).
    implementation(libs.revenuecat.purchases)
    implementation(libs.mlkit.face.detection)
    // GEN-5 (RW-28 item 16): CameraX for the in-app guided selfie —
    // the capture is a live in-app preview, never a hand-off to the
    // stock camera app.
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.ktor.client.android)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.serialization.json)

    // Coroutines
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // Debug
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    // Unit tests: JUnit plus the real org.json (the mockable android.jar's
    // org.json is stubbed; the standalone jar shadows it on the test
    // runtime classpath so the telemetry payload builders run as-is).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // Widget render tests: Robolectric native graphics produces genuine
    // renders of the production Glance widget (no emulator on the build VM).
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("androidx.test.ext:junit-ktx:1.2.1")
    testImplementation("androidx.work:work-testing:2.9.1")
    // RW-169 §7F: the instrumented save-to-photos test (real
    // MediaStore, app/src/androidTest) — runs on a device or
    // emulator via connectedDebugAndroidTest; CI has no
    // instrumented path (see the lane report).
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
