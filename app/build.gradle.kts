import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("io.github.takahirom.roborazzi")
}

val appVersionName = "1.5.0"
val appVersionCode = 6

// Release key from the environment only (see .github/workflows/release.yml).
// Without it a release build is left unsigned; there is no fallback key.
val releaseStore = System.getenv("NAVA_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }

android {
    namespace = "com.navamusic.app"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.navamusic.app"
        minSdk = 24
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        vectorDrawables.useSupportLibrary = false
        // Optional Spotify Web API app for cover search, from the environment
        // only (repo secrets in CI). Empty = Spotify search off.
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"${System.getenv("SPOTIFY_CLIENT_ID").orEmpty()}\"")
        buildConfigField("String", "SPOTIFY_CLIENT_SECRET", "\"${System.getenv("SPOTIFY_CLIENT_SECRET").orEmpty()}\"")
        // Optional mirror of the repo files inside Iran (https base url), tried first.
        buildConfigField("String", "NAVA_MIRROR_BASE", "\"${System.getenv("NAVA_MIRROR_BASE").orEmpty()}\"")
        // Public repos for the catalog and for releases ("owner/name"); empty
        // means hadidevelop/nava-music. See docs/catalog-repo.md.
        buildConfigField("String", "CATALOG_REPO", "\"${System.getenv("NAVA_CATALOG_REPO").orEmpty()}\"")
        buildConfigField("String", "RELEASE_REPO", "\"${System.getenv("NAVA_RELEASE_REPO").orEmpty()}\"")
    }

    // Where the APK is published decides how it updates: "github" offers the
    // release APK, "myket" sends people to the app's page in Myket and never
    // downloads an APK. Same package and signing key for both.
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            isDefault = true
            buildConfigField("String", "STORE", "\"github\"")
        }
        create("myket") {
            dimension = "store"
            buildConfigField("String", "STORE", "\"myket\"")
        }
    }

    signingConfigs {
        if (releaseStore != null && file(releaseStore).exists()) {
            create("release") {
                storeFile = file(releaseStore)
                storePassword = System.getenv("NAVA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("NAVA_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "nava"
                keyPassword = System.getenv("NAVA_KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: System.getenv("NAVA_KEYSTORE_PASSWORD")
                // minSdk 24 reads v2 and v3; the v1 (JAR) signature only adds size.
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        // Same code as release (R8, shrunk resources), for the macrobenchmark
        // and baseline profile runs on an emulator only. Signed with the
        // local debug key so CI can install it; never published.
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Nothing in the APK that only build tools or a debugger read. The
    // AndroidX libraries each bring the same Apache 2.0 text as
    // META-INF/androidx/<group>/<artifact>/LICENSE.txt (about 3.6 KB packed
    // each); one copy ships as assets/licenses/Apache-2.0.txt instead.
    packaging {
        resources {
            excludes += listOf(
                "DebugProbesKt.bin", "/META-INF/*.version", "/META-INF/**/*.kotlin_module", "/kotlin/**",
                "/META-INF/androidx/**/LICENSE.txt",
            )
        }
    }

    // No dependency list in the signing block (it is for Play, unused here).
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    androidResources {
        // Only the two languages the app ships.
        localeFilters += listOf("fa", "en")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-process:2.11.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.palette:palette-ktx:1.1.0")
    implementation("androidx.paging:paging-runtime-ktx:3.5.3")
    implementation("androidx.paging:paging-compose:3.5.3")
    // Sort choices of the lists (plain DataStore, no Preferences/protobuf).
    implementation("androidx.datastore:datastore-core:1.3.0")
    // Backdrop blur for the glass bars (RenderEffect on Android 12+, tinted fallback below).
    implementation("dev.chrisbanes.haze:haze-android:1.7.3")

    val media3 = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-session:$media3")

    val room = "2.8.5"
    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    ksp("androidx.room:room-compiler:$room")

    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.81.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.81.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("org.json:json:20250517")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("androidx.paging:paging-testing:3.5.3")
}
