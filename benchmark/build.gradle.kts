// Macrobenchmark module - not part of the app.
//
// The baseline profile module (see :baselineprofile) captures WHICH methods are
// worth compiling; this module measures whether the result is actually faster,
// and is the only place in the repo that can say "startup took X ms" or "the
// rail walk dropped Y frames" without a field report from a viewer.
//
// It targets :app, launches it on a connected device and measures the app's own
// process. Nothing here ships.
//
// It runs against the app's `benchmark` build type (see app/build.gradle.kts):
// a release-shaped, debug-signed copy, because the benchmark rule refuses a
// debuggable target and a CI-signed release cannot be installed locally.
plugins {
    // No version and no catalog alias: com.android.test comes from the AGP
    // already on the classpath, mounted the same way :baselineprofile does it.
    id("com.android.test")
}

android {
    namespace = "com.kennyb1201.kbstream.benchmark"
    compileSdk = 37

    defaultConfig {
        // A benchmark device is far above the app's own minSdk (26); this is the
        // floor the module needs to build, not the app's.
        minSdk = 28
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The measurement runs inside the app's process, not in a copy of its code.
    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true

    buildTypes {
        // One variant, named for the app variant it drives (see the `benchmark`
        // build type in app/build.gradle.kts). Declaring it here is what gives
        // the module a matching variant: the APP is the non-debuggable copy, and
        // this module's own instrumentation APK is debug-signed to match it.
        create("benchmark") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.uiautomator)
    implementation(libs.benchmark.macro.junit4)
}
