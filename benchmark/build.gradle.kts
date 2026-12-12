// Macrobenchmarks and the baseline profile generator. They run against the
// app's "benchmark" build (release code, debug key, never published) on an
// emulator in CI; see .github/workflows/ci.yml and scripts/ci/bench.py.
plugins {
    id("com.android.test")
}

android {
    namespace = "com.navamusic.app.benchmark"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 24
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The app's GitHub build is the one measured.
        missingDimensionStrategy("store", "github")
    }

    buildTypes {
        create("benchmark") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.test.ext:junit:1.3.0")
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
}

// Only the benchmark variant is built.
androidComponents {
    beforeVariants(selector().all()) { it.enable = it.buildType == "benchmark" }
}
