import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    // Consumes the baseline profile the :baselineprofile generator writes:
    // `./gradlew :app:generateBaselineProfile` on a connected device.
    alias(libs.plugins.baseline.profile)
    // No org.jetbrains.kotlin.android: AGP 9's built-in Kotlin compiles this
    // module's Kotlin sources, and the old plugin is incompatible with AGP 9's
    // new DSL. See the note in the root build file.
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sentry.android.gradle)
    alias(libs.plugins.ktlint)
    // Hilt (spec 2026-11-22, item 3). The graph is being introduced to replace
    // the getInstance companions, one class at a time.
    alias(libs.plugins.hilt)
}

// Dead-import check. The rule set is one rule wide (see .editorconfig), so
// every finding this reports means exactly one thing - an import nothing
// references - and `./gradlew ktlintFormat` removes it. It runs over the app
// and test sources alike: an unused import in a test is the same junk.
ktlint {
    ignoreFailures.set(false)
}

// Compose compiler reports (F2, spec 2026-12-08).
//
// Off by default: they write a file per module on every build and say nothing
// at ship time. `./gradlew :app:compileDebugKotlin -PcomposeReports=true`
// writes `app/build/compose_reports/{composables,classes,module}.txt`; the
// `classes` report is the one that lists a class as unstable and names the
// property responsible, which is what a stability entry has to be justified
// against. A class is only declared stable in the config file when that report
// (and its constructors) prove it, never from another app's list.
composeCompiler {
    if (providers.gradleProperty("composeReports").orNull == "true") {
        reportsDestination = layout.buildDirectory.dir("compose_reports")
        metricsDestination = layout.buildDirectory.dir("compose_reports")
    }
}

// Room's exported schemas. Every @Database with exportSchema = true writes its
// shape here, one JSON per released version, and those files are committed:
// that is what makes a Migration reviewable against the schema it has to carry
// a database to, and what lets the guard test in data/history assert that the
// version the code declares is the version on disk. The watch-history database
// is USER DATA - resume points, watched state - so its history has to be
// readable; the guide database keeps exportSchema = false because it is a
// cache that is deliberately rebuilt when its schema changes.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Kotlin 2.5 metadata: Hilt's javac aggregation task reads compiled classes
// through kotlin-metadata-jvm, and Dagger 2.61 still requests 2.3.21 (reads
// metadata through 2.4.0). Keep the Hilt processor path on the project's
// Kotlin version, matching the KSP path; drop once Dagger updates its reader.
val kotlinMetadataVersion = libs.versions.kotlin.get()
configurations.configureEach {
    if (name.startsWith("hiltAnnotationProcessor")) {
        resolutionStrategy {
            eachDependency {
                if (requested.group == "org.jetbrains.kotlin" &&
                    requested.name == "kotlin-metadata-jvm"
                ) {
                    useVersion(kotlinMetadataVersion)
                }
            }
        }
    }
}

// A Play-distributed build must not request REQUEST_INSTALL_PACKAGES: Play
// treats it as a sensitive permission and rejects a listing that carries it
// without a justification, and a Play build has no in-app self-update to run
// anyway. `-PplayBuild` overlays app/src/play/AndroidManifest.xml, which
// REMOVES the permission from the merged manifest; the default build (no
// property) is byte-for-byte unchanged, so the GitHub self-update release
// keeps it. The overlay is added through the variant API rather than a
// product flavor so the default task names (assembleRelease and friends) do
// not change for the release pipeline.
val playBuild = project.hasProperty("playBuild")

val localProps = Properties()
val localPropsFile = rootProject.file("local.properties")
if (localPropsFile.exists()) {
    localProps.load(localPropsFile.inputStream())
}

val tmdbApiKey = localProps.getProperty("TMDB_API_KEY")
    ?: System.getenv("TMDB_API_KEY")
    ?: ""

// fanart.tv's PROJECT key: a public identifier by construction (it rides every
// request URL and every published APK, exactly as TMDB's does), so it is wired
// the same way and never named as a secret. Blank in a build without it - and a
// blank value is what makes fanart silently off (see data/fanart/FanartTv).
val fanartApiKey = localProps.getProperty("FANART_API_KEY")
    ?: System.getenv("FANART_API_KEY")
    ?: ""

// TheTVDB's PROJECT key: one key for the app, never per user, and public by
// construction - it is the `apikey` in every /v4/login call and therefore in
// every build that talks to TVDB. Wired exactly like TMDB's and fanart's, and
// never named as a secret. Blank in a build without it, which is a working
// build: the episode-order row is simply not offered (see data/tvdb).
val tvdbApiKey = localProps.getProperty("TVDB_API_KEY")
    ?: System.getenv("TVDB_API_KEY")
    ?: ""

val simklClientId = localProps.getProperty("SIMKL_CLIENT_ID")
    ?: System.getenv("SIMKL_CLIENT_ID")
    ?: ""

// AUTH V2's registration (spec 2026-11-16, F0/F4). A V1 client id cannot be
// upgraded - Simkl treats V2 as a second app - so BOTH ids ship and both
// registrations stay live until AUTH V1 is retired (around April 2027). Every
// new sign-in is minted against this one; the V1 id above keeps serving the
// tokens already out there, which is what lets the migration land without a
// forced sign-out. Public by construction, exactly like the V1 id: a device-flow
// public client sends only its client_id, so there is no V2 secret here either
// (pinned by SimklClientConfigTest).
val simklClientIdV2 = localProps.getProperty("SIMKL_CLIENT_ID_V2")
    ?: System.getenv("SIMKL_CLIENT_ID_V2")
    ?: ""

// There is deliberately no SIMKL_CLIENT_SECRET here, and it must not come
// back. Simkl is reached through its PIN (device) flow: the app asks
// /oauth/pin for a user_code, shows it, and polls /oauth/pin/{user_code}
// until the user approves on simkl.com. That flow is a PUBLIC-client flow -
// only client_id (which is public: it is in every authorize URL) travels,
// and no request the app makes has ever carried the secret. Baking it in
// therefore bought nothing and cost plenty: buildConfigField put a live
// secret in a public GPL-3.0 repo's CI configuration and inside every
// distributed APK, where a `strings`-style scan recovers it in seconds.
// SimklRepository.isConfigured() used to require it, which is why its absence
// was invisible: the only effect of the secret was to gate the question
// "is Simkl set up?" on a value nothing consumed.

// Trakt, by client id only - the same rule as Simkl above, and for the same
// reason. Trakt's current authentication guide marks the client secret
// deprecated for user sign-in and points at PKCE for the browser flow; the
// device flow the app actually uses is a public-client flow too. A secret
// compiled in here would be recoverable from every published APK, so if the
// device-token endpoint ever rejects a secret-less request the answer is a
// server-side exchange, never a buildConfigField named *SECRET* (pinned by
// SimklClientConfigTest). The id itself is public by construction.
val traktClientId = localProps.getProperty("TRAKT_CLIENT_ID")
    ?: System.getenv("TRAKT_CLIENT_ID")
    ?: ""

// MyAnimeList, by client id only. MAL's android app type is issued a client id
// and NO client secret, and its OAuth flow is PKCE (Authorization Code with a
// plain challenge), so the id travels in the authorize URL and in the
// X-MAL-CLIENT-ID header on public reads - public by construction, exactly like
// Trakt's. Never a secret: there is none to have.
val malClientId = localProps.getProperty("MAL_CLIENT_ID")
    ?: System.getenv("MAL_CLIENT_ID")
    ?: ""

// Kitsu, by client id only. Its connect is the resource-owner password grant
// (Doorkeeper), which Kitsu's own docs show without app credentials; a
// registered app's id is sent when this build has one and omitted when it does
// not, so a blank value is a working build rather than a broken one. No secret:
// a token issued WITH a secret needs that secret to refresh, this app's
// registration does not use one, and a secret compiled into an APK is
// recoverable from every published build.
val kitsuClientId = localProps.getProperty("KITSU_CLIENT_ID")
    ?: System.getenv("KITSU_CLIENT_ID")
    ?: ""

// AniList, by client id only - and NO secret, since 2026-12-12.
//
// The connect is the Authorization Code grant. Its exchange needs the client
// secret, which shipped inside the APK from 2026-11-14 (AniList removed the
// implicit grant, and the app had no backend). Owner-steps walkthrough,
// 2026-12-12: the exchange moved to the `anilist-exchange` Supabase function
// (supabase/functions/anilist-exchange), the secret is a function secret, and
// this file no longer builds a secret field at all. SimklClientConfigTest now
// allows no `*SECRET*` field, so a provider that grows one fails the build.
//
// A build needs SUPABASE_URL for the connect to work: `AniListConfig.canConnect`
// asks for a client id and a reachable backend. A blank id is an inert row, not
// a broken build.
val aniListClientId = localProps.getProperty("ANILIST_CLIENT_ID")
    ?: System.getenv("ANILIST_CLIENT_ID")
    ?: ""

// BingeCat, by client id only - the same rule as Trakt and Simkl above, and for
// the same reason. The BingeCat contract defines the `bingecat-api-key` header
// as the application's `client_id` ("must match the JSON client_id where a body
// contains one"), and its OAuth discovery advertises
// `token_endpoint_auth_methods_supported: [client_secret_post, none]`: the device
// flow is a PUBLIC-client flow, and a real poll with no secret answers
// `authorization_pending` rather than `invalid_client`. So no `*SECRET*` field
// belongs here (pinned by SimklClientConfigTest), and the id itself is public
// by construction - it travels in every device-code request.
val bingecatClientId = localProps.getProperty("BINGECAT_CLIENT_ID")
    ?: System.getenv("BINGECAT_CLIENT_ID")
    ?: ""

val sentryDsn = localProps.getProperty("SENTRY_DSN")
    ?: System.getenv("SENTRY_DSN")
    ?: ""

val mdbListApiKey = localProps.getProperty("MDBLIST_API_KEY")
    ?: System.getenv("MDBLIST_API_KEY")
    ?: ""

// The YouTube InnerTube web API key is deliberately NOT hardcoded in the
// source. It is a shared, public-client key, but baking a live key into a
// public GPL-3.0 repo (and into every distributed APK, where a `strings` scan
// recovers it) invites third parties to burn its quota. The extractor already
// scrapes the key from the watch page it fetches at runtime
// (`INNERTUBE_API_KEY` in that page); this is only the optional build-time
// fallback for a scrape miss, supplied like every other key through
// local.properties / an environment variable and blank by default.
val innertubeApiKey = (localProps.getProperty("INNERTUBE_API_KEY")
    ?: System.getenv("INNERTUBE_API_KEY")
    ?: "").trim()

// Trim(): a pasted secret or local.properties value with a trailing
// newline/space silently corrupts the apikey header -> Supabase answers
// 401 "Invalid API key" even though the key itself is correct.
val supabaseUrl = (localProps.getProperty("SUPABASE_URL")
    ?: System.getenv("SUPABASE_URL")
    ?: "").trim()

val supabaseAnonKey = (localProps.getProperty("SUPABASE_ANON_KEY")
    ?: localProps.getProperty("SUPABASE_PUBLISHABLE_KEY")
    ?: System.getenv("SUPABASE_ANON_KEY")
    ?: System.getenv("SUPABASE_PUBLISHABLE_KEY")
    ?: "").trim()

// The WEB client ID from Google Cloud Console. A public identifier, not a
// secret: it is the serverClientId Credential Manager uses and is baked into
// the APK by design. Blank means the Google button is not drawn at all.
val googleWebClientId = (localProps.getProperty("GOOGLE_WEB_CLIENT_ID")
    ?: System.getenv("GOOGLE_WEB_CLIENT_ID")
    ?: "").trim()

// TV pairing is enabled only after the owner has deployed the tv-pairing Edge
// Function and the tv_pairing table (release checks O6). Blank or any value
// other than true keeps the TV pairing button hidden; email OTP still works.
val tvPairingEnabled = (localProps.getProperty("TV_PAIRING_ENABLED")
    ?: System.getenv("TV_PAIRING_ENABLED")
    ?: "").trim().equals("true", ignoreCase = true)

// Catch malformed keys at BUILD time instead of as a runtime 401: a key
// that is blank, contains whitespace, or is implausibly short cannot be
// accepted by Supabase, so surface it in the build log immediately.
if (supabaseUrl.isNotBlank()) {
    if (supabaseAnonKey.isBlank()) {
        logger.warn(
            "SUPABASE_URL is set but SUPABASE_ANON_KEY is blank — " +
                "sync sign-in will be disabled in this build."
        )
    } else if (
        supabaseAnonKey.contains(' ') ||
        supabaseAnonKey.length < 30
    ) {
        logger.warn(
            "SUPABASE_ANON_KEY looks malformed (whitespace or < 30 chars) — " +
                "Supabase will reject it with 'Invalid API key'. Re-paste the " +
                "full key (starts with sb_publishable_ or eyJ)."
        )
    }
}

val releaseStoreFile = System.getenv("KBSTREAM_STORE_FILE")
val releaseStorePassword = System.getenv("KBSTREAM_STORE_PASSWORD")
val releaseKeyAlias = System.getenv("KBSTREAM_KEY_ALIAS")
val releaseKeyPassword = System.getenv("KBSTREAM_KEY_PASSWORD")

// Whether a release keystore is actually available (CI passes one through the
// KBSTREAM_* environment variables; a developer machine usually has none).
val releaseSigningConfigured =
    !releaseStoreFile.isNullOrBlank() &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

// The baseline-profile CAPTURE runs on an x86_64 emulator and installs the APK
// it just built, while the release variant is deliberately ARM-only (see the
// release ndk block). Only .github/workflows/baseline-profile.yml passes this
// property, so a released APK still ships exactly the two ABIs it always has.
val captureAbi = providers.gradleProperty("kbstream.captureAbi").orNull

/**
 * True only for the instrumented smoke job (F4): it builds the real release
 * output and signs it with the debug key so an emulator can install it.
 */
val smokeSigning = providers.gradleProperty("kbstream.smokeSigning").isPresent
// F15 desugar matrix (spec 2026-12-16): minSdk 26 has java.time natively and
// nio.file is only reached by unit tests, but library bytecode still decides.
// The default stays nio until a release matrix (nio / minimal / off) passes
// lint NewApi, R8 warnings and the release smoke gate - never flip it blind.
val desugarMode = providers.gradleProperty("kbstream.desugar").orElse("nio").get()

// Release version stamping (set by CI; local builds fall back to dev values).
// VERSION_CODE=github.run_number makes every CI build strictly higher than the
// last, so `adb install -r` upgrades cleanly and bug reports identify builds.
val ciVersionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 1
val ciVersionName = System.getenv("VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "0.1.0-dev"
val ciGitSha = System.getenv("GIT_SHA")?.takeIf { it.isNotBlank() } ?: "local"

// ── The MPV engine's library ───────────────────────────────────────────────
//
// The engine has exactly ONE backend: fortunasxp/mpv-android-libdovi, the
// `mpv-android-lib-libdovi.aar` release AAR fetched into app/libs/ by
// scripts/fetch_mpv_aar.sh. It replaced the Riteshp2001/mpvlibAndroid (Mpv∞)
// `mpvlib-1.1.2.aar` build, which had no Dolby Vision decode at all: its
// libplacebo was built without `-Ddovi`, so a DV title could only ever be
// played as its HDR10 base layer. This one carries libplacebo with
// `-Ddovi=enabled` (DV reshape + HDR metadata read from the RPU), libdovi 3.4.0
// statically linked (m35: this said 3.3.2; build.yml's DOVI_VERSION and
// scripts/build_dovi.sh both pin 3.4.0), FFmpeg n8.1.1 with `dovi_rpudec`, and
// mpv on `vo=gpu-next`
// - so P5, P7, 8.1 and 8.4 are decoded as Dolby Vision rather than flattened.
//
// The two libraries are NOT drop-in compatible at the source level, and that is
// the part worth knowing before touching this: the new AAR reuses the
// `io.github.abdallahmehiz:mpv-android-lib` shell (its `classes.jar`,
// `libplayer.so`, `libc++_shared.so` and `libxml2.so`) and only swaps the
// `libmpv.so`/FFmpeg natives, so the Java class it exposes is `is.xyz.mpv.MPV`
// (a class) rather than the old `is.xyz.mpv.MPVLib` (a Kotlin object). That is
// the same API the removed `src/mpvnuvio` arm wrapped, and it is why
// `MpvBackend` holds an instance now instead of delegating to a singleton.
//
// `MpvPlayerView` drives `ui/player/MpvEngineApi.kt` + `MpvBackend`, whose one
// implementation lives in a source directory of its own (src/mpvrites),
// deliberately OUTSIDE src/main. No reflection, no second player, no second
// engine.
val mpvEngineSourceDir = "src/mpvrites"

android {
    namespace = "com.kennyb1201.kbstream"
    // 37, not 35: the androidx 1.19 / Compose 1.12 generation requires it,
    // and AGP 9.4 is the first AGP that supports it.
    //
    // ...and 37.1 as the minor (2026-12-01, Compose BOM 2026.11.01): Compose
    // 1.13's AAR metadata declares a compileSdk of 37.1, and
    // checkDebugAarMetadata fails the build against android-37.0. The minor is
    // a separate property rather than a dotted int, so the major stays the
    // literal `compileSdk = 37` every pin and comment in this tree reads.
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.kennyb1201.kbstream"
        // 26, not 24: this is the app's OWN floor now. PlayerEngine refuses the
        // MPV engine below 26, and without the FFmpeg extension ExoPlayer has
        // no software video, so an API 24-25 box was already
        // ExoPlayer-on-MediaCodec only. (The MPV AAR declares minSdk 21 - below
        // this - so no tools:overrideLibrary is needed either way; the previous
        // mpvlibAndroid AAR declared 24, also below.) work-runtime 2.12
        // (minSdk 24) is satisfied by 26 as well.
        minSdk = 26
        // 36, not 35: Play rejects updates from phone/tablet/foldable apps that
        // do not target API 36+, and this manifest also carries a plain LAUNCHER
        // category, so the same AAB is distributed to those form factors (the
        // leanback/TV entry only needs API 34 and is unaffected either way).
        // compileSdk 37 already satisfies the build requirement. The API-36
        // behavior changes (edge-to-edge enforcement, predictive back, tablet
        // orientation locks) still need a device pass.
        targetSdk = 36
        // Instrumentation: the release smoke suite in app/src/androidTest has
        // never had a runner to launch under, so nothing ever installed a built
        // APK (release blocker spec 2026-12-11, F4).
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = ciVersionCode
        versionName = ciVersionName

        // The launcher label lives in a resource rather than in the manifest so
        // the debug build can present itself as "KBStream Debug" beside the
        // tagged release instead of as a second identical icon.
        resValue("string", "app_name", "KBStream")
        // The global-search provider's authority. The release value is the
        // historical one, unchanged; the debug build overrides it below, because
        // two installed packages cannot publish the same provider authority.
        resValue(
            "string",
            "search_suggest_authority",
            "com.kennyb1201.kbstream.search"
        )

        // The self-update flow is compiled into every build's UI, but a Play
        // build must not have it at all: `-PplayBuild` strips
        // REQUEST_INSTALL_PACKAGES from the merged manifest, so the offer could
        // only ever end in a failed install (and asking for it is a policy
        // risk). The flag is what lets the Kotlin side hide the Settings row and
        // no-op the check, exactly as the manifest overlay drops the permission
        // (see `playBuild` above).
        buildConfigField("Boolean", "PLAY_BUILD", playBuild.toString())
        buildConfigField("String", "TMDB_API_KEY", "\"$tmdbApiKey\"")
        buildConfigField("String", "FANART_API_KEY", "\"$fanartApiKey\"")
        buildConfigField("String", "TVDB_API_KEY", "\"$tvdbApiKey\"")
        buildConfigField("String", "SIMKL_CLIENT_ID", "\"$simklClientId\"")
        buildConfigField("String", "SIMKL_CLIENT_ID_V2", "\"$simklClientIdV2\"")
        buildConfigField("String", "TRAKT_CLIENT_ID", "\"$traktClientId\"")
        buildConfigField("String", "MAL_CLIENT_ID", "\"$malClientId\"")
        buildConfigField("String", "KITSU_CLIENT_ID", "\"$kitsuClientId\"")
        buildConfigField("String", "ANILIST_CLIENT_ID", "\"$aniListClientId\"")
        buildConfigField("String", "BINGECAT_CLIENT_ID", "\"$bingecatClientId\"")
        buildConfigField("String", "SENTRY_DSN", "\"$sentryDsn\"")
        buildConfigField("String", "MDBLIST_API_KEY", "\"$mdbListApiKey\"")
        buildConfigField("String", "INNERTUBE_API_KEY", "\"$innertubeApiKey\"")
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
        buildConfigField("Boolean", "TV_PAIRING_ENABLED", tvPairingEnabled.toString())
        buildConfigField("String", "GIT_SHA", "\"$ciGitSha\"")
    }
    buildFeatures {
        compose = true
        buildConfig = true
        // resValue carries the launcher label and the per-variant search
        // authority (see defaultConfig / debug below). AGP 9 leaves the
        // feature off unless it is asked for.
        resValues = true
    }

    // English only. The app's own strings are English (see the strings.xml),
    // but its AndroidX / Material / Play dependencies ship dozens of
    // translations no user of this build will ever see. Dropping the
    // values-<locale> folders is a straight APK-size win, and the default
    // (unqualified) resources are always kept. This is AGP 9's replacement
    // for the removed `resConfigs`/`resourceConfigurations` DSL.
    androidResources {
        localeFilters += "en"
    }

    signingConfigs {
        create("release") {
            if (releaseSigningConfigured) {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        // A debug build is a SIDE-BY-SIDE testing build, not a replacement for
        // the tagged install. Its own applicationId lets both APKs be installed
        // at once (Android keeps one install per package), which is also what
        // makes the debug signing key harmless to the release install; its own
        // search authority keeps the two providers from colliding; and its own
        // label distinguishes the launcher entries. Its data directory, profiles
        // and sign-in are its own - the two installs share nothing.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            resValue("string", "app_name", "KBStream Debug")
            resValue(
                "string",
                "search_suggest_authority",
                "com.kennyb1201.kbstream.debug.search"
            )
        }
        release {
            // A release built without the KBSTREAM_* variables is UNSIGNED, and
            // AGP says nothing about it: the task still succeeds, the output is
            // `app-release-unsigned.apk`, and a developer who then installs or
            // hands out that file finds out at the worst possible moment. The
            // warning is per CONFIGURATION and only when a release task is
            // actually being asked for, so a debug build stays quiet; CI always
            // passes the variables, so this never fires there.
            if (!releaseSigningConfigured &&
                gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }
            ) {
                logger.warn(
                    "KBSTREAM: this build asks for a release variant with no " +
                        "KBSTREAM_STORE_FILE / _STORE_PASSWORD / _KEY_ALIAS / " +
                        "_KEY_PASSWORD in the environment, so the APK will be " +
                        "UNSIGNED (app-release-unsigned.apk) and cannot be " +
                        "installed over a signed one. " +
                        "See README > Baseline profile for the debug-keystore " +
                        "values, or export the real keystore's."
                )
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // The instrumented smoke gate (release blocker spec 2026-12-11, F4)
            // installs RELEASE, not debug: R8 with Moshi, Hilt and sentry-native
            // is where a release-only crash hides. A CI-signed release cannot be
            // installed by an emulator job without the keystore, so that one job
            // passes -Pkbstream.smokeSigning: the same minified, shrunk output,
            // signed with the debug key (and carrying every ABI, because the
            // runner is x86_64). Nothing else passes the property, so the
            // published APK is untouched.
            signingConfig = if (smokeSigning) {
                signingConfigs.getByName("debug")
            } else {
                signingConfigs.getByName("release")
            }
            // Release ships to ARM televisions. The merged native set carries
            // FOUR ABIs - libmpv's FFmpeg stack and sentry-native each bring
            // their own - of which two are real targets: arm64-v8a on newer
            // boxes, armeabi-v7a on the older/Fire TV sticks this is built
            // for. The other two, x86 and x86_64, are emulator-only and are
            // pure dead weight in an APK no emulator will install.
            //
            // AGP applies abiFilters at PACKAGING, not at merge or strip (both
            // intermediates still list every ABI); confirmed by building a
            // debug APK with a filter and finding only that ABI's lib/ dir in
            // it. Debug is deliberately left unfiltered so an x86_64 emulator
            // can still run the app.
            //
            // debugSymbolLevel: Play Console's own native crash reports are
            // built from the symbols the AAB carries, and this app's crashes
            // are mostly native (MPV, FFmpeg, libass, libdovi). Without this,
            // Play shows addresses where Sentry shows frames - the Sentry
            // upload on a tag is not a substitute, because Play vitals never
            // see that upload. "symbol_table", not "full" (decision
            // 2026-12-11, docs/play_listing.md): function-level frames for a
            // small size cost; CI prints the AAB size so the cost is measured.
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
                // The smoke job installs on an emulator, which needs the ABI the
                // host runs. Only the smoke property takes the filter off.
                if (smokeSigning) abiFilters.clear()
                debugSymbolLevel = "symbol_table"
                // Belt and braces for the profile CAPTURE, which runs on an
                // x86_64 emulator: the variant the generator installs is built
                // from this block. The plugin may override the filter for its
                // own variant (it targets the connected device's ABI), in which
                // case this is inert - and if it does not, this is what makes
                // the APK installable on the emulator at all. Nothing but the
                // generation workflow passes the property.
                if (captureAbi != null) abiFilters += captureAbi
            }
        }
        // Macrobenchmark variant (2026-12-06): a copy of release - minified,
        // shrunk, not debuggable - signed with the DEBUG key so
        // `:benchmark:connectedBenchmarkAndroidTest` can install it on a bench
        // device without the CI keystore. The benchmark rule refuses a
        // debuggable target, so `debug` cannot be measured; and a CI-signed
        // release cannot be installed locally. Nothing in the release pipeline
        // builds this variant, and it is not a side-by-side install: the
        // applicationId is the real one, because the benchmark measures the
        // package it launches.
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            // Release filters to the two TV ABIs. A bench device may be an
            // x86_64 emulator, so this copy carries every ABI the app supports
            // (initWith copies the release filter, hence the clear).
            ndk {
                abiFilters.clear()
            }
        }
    }

    // Sentry: upload the R8 mapping on release builds so crash reports
    // arrive with real class/method names instead of obfuscated ones
    // (MainActivity.i). Auth comes from SENTRY_AUTH_TOKEN (CI secret) or
    // sentryAuthToken in local.properties; without a token the build still
    // succeeds — mapping upload is skipped with a warning.
    sentry {
        includeProguardMapping.set(true)
        telemetry.set(false)
        // Default to the main sentry.io host. The org token is a sentry.io
        // token and that host performs the region redirect itself; a
        // hardcoded region endpoint (us.sentry.io) only helps upload-only
        // tokens, and mismatching the host is what made uploads fail.
        url.set(
            System.getenv("SENTRY_URL")
                ?: localProps.getProperty("SENTRY_URL")
                ?: "https://sentry.io"
        )
        org.set(
            System.getenv("SENTRY_ORG")
                ?: localProps.getProperty("SENTRY_ORG")
                ?: "kbstream"
        )
        projectName.set(
            System.getenv("SENTRY_PROJECT")
                ?: localProps.getProperty("SENTRY_PROJECT")
                ?: "android"
        )
        authToken.set(
            System.getenv("SENTRY_AUTH_TOKEN")
                ?: localProps.getProperty("SENTRY_AUTH_TOKEN")
        )
        tracingInstrumentation { enabled.set(false) }
        // Native symbols are THE crash class this app has: libmpv, the
        // software FFmpeg decoder, the MediaCodec shim and the Dolby Vision
        // compat layer all abort in native code, where a SIGSEGV/SIGABRT never
        // becomes a Java exception. Only the ProGuard mapping was uploaded, so
        // those reports arrived as raw addresses - the same as no report at
        // all. Explicit rather than left to the plugin default, so a default
        // flip cannot take it away without a diff.
        uploadNativeSymbols.set(true)
        // Sources are not needed to symbolicate; only the symbol table is.
        includeNativeSources.set(false)
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = desugarMode != "off"
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // No kotlinOptions block: AGP 9's built-in Kotlin takes the Kotlin
    // jvmTarget from compileOptions.targetCompatibility (17 above), so setting
    // it here again would be redundant - and the DSL is gone in AGP 9 anyway.

    // Android Lint is the gate the audit found missing: nothing else in this
    // tree flags an API reached above minSdk without a guard, a resource used
    // as the wrong type, or a component that cannot be instantiated - and the
    // ktlint configuration above is deliberately one rule wide.
    //
    // It runs in CI (.github/workflows/build.yml), never locally on purpose: a
    // container small enough to need gradle.properties' 3 GiB daemon heap
    // cannot run lint's whole-source analysis without the daemon being
    // OOM-killed mid-run.
    //
    // Errors fail the build; warnings are reported and uploaded as an artifact.
    // That split is the point - the issues lint calls errors are the ones that
    // crash on a TV with no debugger attached, whereas its style opinions (and
    // its new-dependency-available nudges) must not be what blocks a release.
    lint {
        abortOnError = true
        warningsAsErrors = false
        // Test sources are not shipped in the APK.
        checkTestSources = false
        // Assemble-release already runs lintVitalRelease (the fatal subset) on
        // every release build; this keeps that in place and adds the full
        // analysis on the debug variant in CI.
        checkReleaseBuilds = true
        // Single-language app by design (res/values/strings.xml holds one entry
        // and there is no values-<locale>): "this string is not translated" and
        // "this translation is redundant" describe the intent here, not a bug.
        // Only these two, and only because they are warnings: a check that can
        // fail the build stays on.
        disable += "MissingTranslation"
        disable += "ExtraTranslation"
        // The one thing lint cannot infer on its own: media3's `@UnstableApi`
        // (an androidx.annotation.RequiresOptIn(ERROR) marker) is opted into
        // project-wide there, because the marker's granularity is the library
        // and this app uses that library throughout. See the file for why, and
        // note the check itself stays enabled for every other marker.
        lintConfig = file("lint.xml")
        // No htmlReport/xmlReport here: AGP 9 removed both flags because lint
        // now always writes its HTML and XML reports (the CI upload still finds
        // them at app/build/reports/lint-results-release.{html,xml}).
    }

    // Which variant the INSTRUMENTED tests build against. AGP defaults this to
    // `debug`, where only `connectedDebugAndroidTest` exists - so the smoke job's
    // `connectedReleaseAndroidTest` failed as "Task not found" (Android smoke
    // #76-#77, 2026-12-12), and the minified-release scenario the job exists for
    // (R8 plus Moshi, Hilt and sentry-native) had never run on a device.
    //
    // Only the smoke invocation asks for release, with the same
    // -Pkbstream.smokeSigning that signs it with the debug key; every other build
    // keeps the debug androidTest that the benchmark and profile jobs use.
    testBuildType = if (smokeSigning) "release" else "debug"

    testOptions {
        // Unit tests build real media3 Formats (the audio track label reads
        // Format.language / codecs / sampleMimeType), and Format's constructor
        // normalizes the language through Util.normalizeLanguageCode, which
        // calls android.text.TextUtils. Without this the stub jar throws
        // "Method isEmpty in android.text.TextUtils not mocked" from every
        // such test.
        unitTests.isReturnDefaultValues = true
        // Robolectric tests resolve resources and assets through the merged
        // debug resources: without this the migration test cannot read the
        // exported schemas it is handed (see the assets wiring below), and
        // Room's helper reports them as missing.
        unitTests.isIncludeAndroidResources = true
    }

    // A note for `:app:generateBaselineProfile`, whose failures are confusing:
    // the profile-capturing variants the baseline profile plugin adds
    // (nonMinifiedRelease, benchmark) INHERIT the release signing config above,
    // because the generator installs the app on the device. On a machine where
    // the KBSTREAM_* variables are unset that config is empty, so the run stops
    // at the install step with INSTALL_PARSE_FAILED_NO_CERTIFICATES and nothing
    // in the message mentions signing. Point those four variables at the debug
    // keystore to capture a profile locally - see README, "Baseline profile".
    sourceSets {
        // MpvBackend's own directory (see the MPV library note above this
        // `android {}`): kept outside src/main so the seam file lives with the
        // library it wraps. `kotlin { srcDir }` rather than `java`, because that
        // is where AGP's built-in Kotlin looks for a source set's Kotlin files.
        getByName("main") { kotlin { srcDir("$projectDir/$mpvEngineSourceDir") } }

        // MigrationTestHelper reads the exported schemas from ASSETS, not from
        // the filesystem: it looks for "<database class name>/<version>.json"
        // in the instrumentation context's assets, and refuses to run without
        // it. The committed app/schemas directory is exactly that tree, so it
        // is wired in as an asset root - the same directory the KSP
        // room.schemaLocation argument above writes.
        //
        // On the debug and release VARIANTS rather than a test source set:
        // local unit tests resolve assets through the merged assets of the
        // variant under test (com/android/tools/test_config.properties ->
        // android_merged_assets), so anything added to the `test` source set is
        // never seen - and a release unit-test run reads the RELEASE merged
        // assets, not debug's.
        //
        // Release is here because that run now exists (the release-variant test
        // gate in CI) and went red the first time it was asked to be green:
        // WatchHistoryMigrationTest could not open
        // `...WatchHistoryDatabase/13.json` - MigrationTestHelper reads schemas
        // from assets - and failed with FileNotFoundException on both migration
        // tests while the same tests passed on debug. It costs the released APK
        // 36KB of JSON, which is the schema the APK already carries in compiled
        // form.
        listOf("debug", "release").forEach { variant ->
            getByName(variant) { assets.directories.add("$projectDir/schemas") }
        }
    }
}

// Keep the generated baseline profile in the source tree rather than in build/:
// it is input to the build (and reviewable in a diff), the way the exported Room
// schemas are. Without a generated file this is a no-op.
//
// This used to live inside buildTypes.release as `baselineProfile { saveInSrc =
// true }`. AGP 9 dropped saveInSrc from the build-type DSL (the build-type
// BaselineProfile interface now only carries ignoreFrom/
// ignoreFromAllExternalDependencies); the androidx baseline-profile plugin's own
// top-level `baselineProfile` extension still exposes it, so the setting moved
// here. Set once for every variant, which is what the property always did.
baselineProfile {
    saveInSrc = true
}




dependencies {
    // The other half of the baseline profile: the module that CAPTURES it.
    //
    // Without this the consumer plugin has no producer for the release variant,
    // so `:app:generateBaselineProfile` succeeds having generated nothing, the
    // copy-into-src task writes no file, and the profile stays empty forever.
    // The plugin says so in one warning line ("no dependency has been set for
    // variant `release`, so no baseline profile will be generated for it") that
    // scrolls past in a CI log - which is how the first two runs of the
    // generation workflow ended green on the step that mattered and produced
    // nothing to upload.
    baselineProfile(project(":baselineprofile"))

    implementation(libs.androidx.core.ktx)
    // EncryptedSharedPreferences backs the auth-token stores (Supabase session,
    // Simkl token, MDBList key). The key is held in the AndroidKeyStore and
    // never leaves the device, so a rooted box or a pulled prefs file yields
    // ciphertext instead of a live session that can be replayed off-device.
    implementation(libs.androidx.security.crypto)
    // Where the preference files live now (spec 2026-11-22, DataStore). Nothing
    // reads DataStore directly: `Prefs.file` returns a SharedPreferences over
    // one of these files, so the thousand-odd get/put call sites never learn
    // that the storage under them changed. The one-time adoption of the old
    // XML stores is `SharedPreferencesMigration` in that shim.
    implementation(libs.androidx.datastore.preferences)
    // The dependency graph that is replacing the getInstance companions (spec
    // 2026-11-22, item 3). Its first job is delegation: every provider below
    // returns the instance the legacy accessor already owns, so nothing has two
    // copies of a repository while the call sites move.
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // Matching metadata reader on the KSP processor path: see the catalog
    // note and the hiltAnnotationProcessor resolution rule above.
    ksp(libs.kotlin.metadata.jvm)
    // `hiltViewModel()`: a `@HiltViewModel` is built by the graph, so a screen
    // stops naming the constructor in its default argument. The navigation-free
    // bridge: this spec must not drag navigation-compose in ahead of item 5.
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    // The encrypted token store (spec 2026-11-22, DataStore phase 3): a DataStore
    // file whose bytes are Tink-encrypted under a keyset that lives in the
    // AndroidKeyStore, replacing the deprecated EncryptedSharedPreferences. The
    // okio dependency is this module naming the stream types datastore-tink's
    // serializer hands back.
    implementation(libs.androidx.datastore.tink)
    implementation(libs.tink.android)
    implementation(libs.okio)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // Paging 3, Compose half. The "Open in Grid" full-catalog screen pages a
    // single addon catalog by item offset, which is exactly what a PagingSource
    // models: the source owns the offset bookkeeping, de-dupe and end-of-list
    // detection, and the screen reads one LazyPagingItems instead of a hand-
    // rolled items/isLoadingMore/hasMore/error state machine. paging-compose
    // brings paging-common (Pager/PagingConfig/PagingSource); paging-runtime is
    // the LiveData/RxJava half and is not needed here.
    implementation(libs.androidx.paging.compose)
    // Navigation Compose (spec 2026-11-22, item 5, phase F0). The migration is a
    // strangler: MainActivity keeps rendering through its `AnimatedContent`
    // until a destination is migrated, and `navigateTo` decides which system
    // owns the next screen. Nothing routes through this yet - the dependency,
    // the route table (`ui/navigation/NavRoutes.kt`) and that seam are phase F0,
    // and its acceptance is a byte-identical walk.
    implementation(libs.androidx.navigation.compose)
    // Play In-App Updates: the updater for the Play-distributed build, and the
    // reason that build has no GitHub-release offer at all. `-PplayBuild`
    // strips REQUEST_INSTALL_PACKAGES from the merged manifest, so a Play
    // install cannot replace its own APK - Play does it, through the flexible
    // flow in PlayUpdater. The library is on the sideloaded classpath too, but
    // nothing calls it there: PLAY_BUILD is a constant false, so R8 removes
    // the object and its dependency from the released APK.
    implementation(libs.google.play.app.update)
    // Chromecast sender, phones only (spec: cast-sender v1). The receiver is
    // Play's own default media receiver - no branded receiver app - so the
    // phone loads a URL onto the TV and keeps the session. Cast is deliberately
    // NOT an engine: it routes ahead of the engine `when` at launch, which is
    // why only the sender half of the SDK is here.
    implementation(libs.google.play.services.cast)
    implementation(libs.androidx.mediarouter)
    // `app-update` brings play-services-basement 18.1.0, whose POM declares
    // androidx.fragment 1.0.0. Lint rejects that pairing with androidx.activity
    // (InvalidFragmentVersionForActivityResult: FragmentActivity before 1.3.0
    // never called super.onRequestPermissionsResult, so ActivityResult
    // callbacks could be dropped) - and the nine call sites it flagged are the
    // app's own registerForActivityResult uses, not this library's. Nothing here
    // extends a Fragment. The pin only lifts that transitive copy to a supported
    // one; see the catalog entry for why it is not an exclusion instead.
    implementation(libs.androidx.fragment)

    // One view in the whole app draws with it: the player's clearlogo slot in
    // player_chrome.xml, where `layout_constraintWidth_max` is the only way to
    // say "the header's width, capped at the TV's 400dp". See the version note
    // in gradle/libs.versions.toml.
    implementation(libs.androidx.constraintlayout)

    implementation(libs.androidx.compose.runtime)

    implementation(libs.androidx.tv.material)
    // Compose 1.12.1 / material3 1.4.0. This BOM sat at 2024.09.03 (Compose
    // 1.7) for as long as it did because nothing newer fit under AGP 8.6.0 +
    // compileSdk 35 - see the ceiling note in .github/dependabot.yml - and
    // because the Compose compiler used to move with it: on Kotlin 2.x the
    // compiler ships WITH the Kotlin version (2.4.20 here), so a BOM bump is a
    // version bump and not a compiler migration. tv-material 1.1.0 needs at
    // least 1.10.3, which is what pins the floor of this line.
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui.base)
    implementation(libs.androidx.compose.material3)
    // Window size classes (spec 2026-11-22, adaptive layouts): the one place a
    // phone/tablet layout decides between Compact, Medium and Expanded. BOM-
    // owned, so its version moves with material3. Nothing outside ui/mobile/
    // reads it - the TV never composes those files, and MobileWindowSize.kt
    // answers Compact before the platform is asked at all.
    // Accessed by the catalog's own alias: `class` is a Kotlin keyword, so an
    // accessor ending in it does not compile (see libs.versions.toml, which
    // names this module androidx-compose-window-size for exactly that reason).
    implementation(libs.androidx.compose.window.size)
    implementation(libs.androidx.compose.material.icons.extended)
    // Retrofit 3 is the line that pairs with OkHttp 5 (Retrofit 2.11 pins
    // OkHttp 4), and both stay in the retrofit2/okhttp3 packages, so this is
    // a version bump rather than an import rewrite. They move together:
    // bumping OkHttp alone would leave Retrofit compiled against OkHttp 4.
    implementation(libs.retrofit.core)
    implementation(libs.retrofit.converter.moshi)
    implementation(libs.okhttp.core)
    implementation(libs.okhttp.logging.interceptor)
    // Transparent Brotli (Content-Encoding: br) decoding, installed on the
    // shared base client (see BaseHttpClient). Addon catalogs, TMDB and the
    // tracker APIs are all JSON over HTTP, and Brotli shrinks those payloads
    // ~20% against gzip - on a 1.7 GB TV box the win is mostly in the JSON
    // parse and the time-to-first-rail, not just bytes.
    implementation(libs.okhttp.brotli)
    // Moshi, the code-generation half. Every model in this app is annotated
    // @JsonClass(generateAdapter = true), and without this processor those
    // 129 annotations do nothing at all: Moshi falls back to kotlin-reflect
    // for every single type. KSP emits one *JsonAdapter per model, so JSON
    // parsing runs generated code instead of reflection.
    //
    // It is also what makes the R8 rules in app/proguard-rules.pro narrowable:
    // a generated adapter reads its model's fields directly, so the model no
    // longer has to be kept member-for-member, only name-for-name (Moshi finds
    // the adapter by name). Keep this version in lockstep with moshi-kotlin
    // below — the generated adapters and the runtime are the same artifact's
    // two halves.
    ksp(libs.moshi.codegen)
    // The reflective half, kept as the FALLBACK for a type with no annotation.
    // Every Moshi.Builder below adds it with addLast() rather than add():
    // Moshi consults factories in order, so adding it first would let
    // reflection claim every model before the generated adapter is ever
    // looked up, and this dependency would be dead weight.
    implementation(libs.moshi.kotlin)
    // The phone-as-a-remote channel: the TV runs a small WebSocket server on
    // the Wi-Fi interface, the phone opens it with the OkHttp already here.
    implementation(libs.nanohttpd.websocket)
    implementation(libs.zxing.core)

    // Baseline profiles, runtime half. The profile itself (a list of the
    // classes/methods startup touches) is captured by :baselineprofile on a
    // device and committed under app/src/release/generated/baselineProfiles/;
    // this dependency is what INSTALLS it. Android 12+ compiles a profile at
    // install time on its own, but an app that installs itself from a GitHub
    // release - which is how this one ships, see AppUpdater - is never
    // installed by Play, so on the API 23-30 boxes it also runs on, nothing
    // would apply the profile without this. Small, and it does nothing when no
    // profile is present.
    implementation(libs.androidx.profileinstaller)

    // Crash reporting (Sentry)
    // Sentry Android 8.x. The Gradle plugin stays at 6.23.0: it is versioned
    // independently of the SDK and 6.23.0 is the current release, so the SDK
    // major is the only thing that moves. 8.x rejects nothing the reporter
    // uses (SentryAndroid.init, dsn/release/dist/setTag, beforeSend,
    // beforeBreadcrumb, Sentry.captureException), so this is a version bump.
    implementation(libs.sentry.android)

    // Supabase (cross-device sync): auth + Postgres REST + realtime channels.
    //
    // supabase-kt 3.x renamed the auth module: gotrue-kt is no longer
    // published, and the package moved from io.github.jan.supabase.gotrue to
    // io.github.jan.supabase.auth (SessionStatus moved again, to
    // ...auth.status). 3.x also requires Ktor 3, so the engine below moved
    // with it.
    //
    // 3.9.0 is a FLOOR, not a preference: on 3.8.0 and earlier, an auth event
    // (session restore or a background token refresh) that lands while a
    // realtime channel exists but the websocket is not open reaches
    // RealtimeImpl.getWebsocket() and throws IllegalStateException("Websocket
    // not yet initialized") on the SDK's own supervisor scope - which carries
    // no exception handler, so it is uncaught and kills the process (Sentry
    // ANDROID-Y on 0.9.136, a fatal in NativePlayerActivity). Realtime's hop
    // through subscribe()/updateAuth() suspends across the token refresh, so
    // the socket can also be closed underneath it by the SDK's own reconnect
    // or heartbeat logic; app-side ordering (connecting before session
    // restore, see SupabaseSync.startClient) narrows the window but cannot
    // close it. 3.9.0 makes the websocket nullable with a check at every use
    // AND installs a CoroutineExceptionHandler on that scope, so a race logs
    // and reconnects instead of dying. Pinned by RealtimeConnectContractTest;
    // do not downgrade without re-reading that test.
    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.auth)
    implementation(libs.supabase.postgrest)
    implementation(libs.supabase.realtime)
    // Native Google sign-in on phones: Credential Manager + Google ID helper.
    // No browser/deep-link OAuth flow and no legacy play-services-auth API.
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    // MUST be the OkHttp engine, not ktor-client-android. Realtime needs a
    // WebSocket-capable Ktor engine; the Android engine is HttpURLConnection
    // based and exposes NO WebSocketCapability, so every channel join dies
    // with "Engine doesn't support WebSocketCapability" and the SDK retries
    // forever. That left live sync dead AND made the 15s realtime health
    // watcher rebuild three dead channels + run a full pullAll on every
    // cycle, i.e. permanent background network/DB churn during playback.
    // OkHttp is already a dependency here (REST datasource, Coil).
    implementation(libs.ktor.client.okhttp)
    // 1.11.0, the current stable. It started as the floor Ktor 3 / supabase-kt
    // 3 set when they moved to Kotlin 2.x (leaving 1.7.3 here forced a
    // downgrade of the runtime they are built against) and it matches the
    // Kotlin 2.4.20 serialization plugin compiling against it: the sync
    // payload, outbox queue, profile and hidden-title models all serialize
    // through this runtime.
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.media3.exoplayer.core)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.exoplayer.rtsp)
    // Microsoft Smooth Streaming (MSS), the Silverlight-era adaptive format:
    // ".../stream.ism/Manifest", still served by IIS Media Services and some
    // CDNs. Small module, and Media3's DefaultMediaSourceFactory picks it up by
    // class name (SsMediaSource$Factory) once it is on the classpath - see
    // resolveMimeType in NativePlayerActivity, which is what puts the mime on
    // the MediaItem for a URL that has no extension to key off.
    implementation(libs.media3.exoplayer.smoothstreaming)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)
    // Offline downloads (data/download). The download index needs media3's
    // StandaloneDatabaseProvider and the bytes live in a SimpleCache, so both
    // modules are named here even though media3-exoplayer already pulls them in:
    // a direct import should not depend on somebody else's transitive graph
    // staying the shape it is today. Same version.ref as every other media3
    // line, so they can never drift apart.
    implementation(libs.media3.database)
    implementation(libs.media3.datasource)
    // FFmpeg decoder extension.
    //
    // There is no published build of media3's decoder_ffmpeg we can use: the
    // extension subclasses media3's decoder internals, so it only works when it
    // is compiled against the exact media3 release on the classpath, and the
    // one prebuilt available (org.jellyfin.media3:media3-ffmpeg-decoder) stopped
    // at 1.9.0+1 — it has no 1.10/1.11 build. It also carries AUDIO decoders
    // only, so its video renderer answers UNSUPPORTED for every video mime and
    // never claims a track. Pinning media3 at 1.9.0 to keep that fallback alive
    // would freeze three media3 releases of decoder and container fixes, so the
    // fallback is gone and our own video-enabled AAR is the only source.
    //
    // scripts/build_ffmpeg_video.sh builds that AAR from the matching
    // androidx/media git tag into libs/media3-ffmpeg-decoder.aar (gitignored,
    // so it survives across builds once produced), and the build workflow runs
    // it in a cached step whose "Verify FFmpeg extension was produced" check
    // fails the release unless the AAR exists. Every published APK therefore
    // ships a matching video-enabled FFmpeg. Locally, either run the script
    // (JDK 17, NDK r28c, ~10 GB disk, tens of minutes the first time) or drop
    // the AAR from a previous build run's "media3-ffmpeg-decoder-video"
    // artifact into libs/.
    //
    // Once it is there this is the whole swap: SplitModeRenderersFactory
    // already runs the video extension renderer in EXTENSION_RENDERER_MODE_ON,
    // so the software video decoder joins behind MediaCodec with no code change
    // once the library actually has video decoders.
    //
    // Why this extension and not a prebuilt one: media3's decoder_ffmpeg
    // ships its FFmpeg as libffmpegJNI.so, which can sit next to libmpv.
    // NextLib and the other prebuilt video extensions bundle libavcodec.so /
    // libavutil.so / libswscale.so — the same sonames libmpv already
    // provides — and two dependencies shipping one native library name break
    // the build (or silently keep only one engine's copy).
    val localFfmpegAar = rootProject.file("libs/media3-ffmpeg-decoder.aar")
    if (localFfmpegAar.exists()) {
        logger.lifecycle("FFmpeg extension: using video-enabled ${localFfmpegAar.name}")
        implementation(files(localFfmpegAar))
    } else {
        logger.warn(
            "FFmpeg extension: libs/media3-ffmpeg-decoder.aar not found — this " +
                "build has NO FFmpeg extension in ExoPlayer, so software VIDEO " +
                "decoding (10-bit AVC/HEVC, VP9 profile 2, AV1, MPEG-2, VC-1) " +
                "and the audio codecs MediaCodec does not guarantee (AC-3/E-AC-3, " +
                "DTS, TrueHD, MP2, WMA, AC-4) are only available through the MPV " +
                "engine. Run scripts/build_ffmpeg_video.sh, or drop the " +
                "\"media3-ffmpeg-decoder-video\" artifact from a previous build " +
                "workflow run into libs/, to produce the AAR."
        )
    }

    // Backup playback engine (MPV): what plays a title when ExoPlayer cannot
    // — decoder-resource exhaustion on Realtek/TCL boxes, containers/codecs
    // MediaCodec has no decoder for, and fansub ASS/SSA typesetting (mpv
    // renders it with libass). It bundles its own FFmpeg + mpv + libass +
    // libplayer as native libraries for all four ABIs, so it needs no other
    // dependency and no app-side extraction.
    //
    // The backend is the fortunasxp/mpv-android-libdovi build: the mpv-android
    // library with a Dolby Vision-capable libplacebo and libdovi statically
    // linked, on `vo=gpu-next`. The library it replaced
    // (Riteshp2001/mpvlibAndroid) could not decode DV at all - no `-Ddovi` in
    // its libplacebo - so this is a capability change, not just a rebuild. It
    // reuses the `io.github.abdallahmehiz:mpv-android-lib` shell and therefore
    // exposes `is.xyz.mpv.MPV` as a class; `src/mpvrites/.../MpvBackend.kt` is
    // the only file that names it.
    //
    // It is not on Maven Central: it is a release AAR, consumed as a file
    // dependency. A ~155 MB binary is deliberately not vendored in git
    // (app/libs/ is gitignored, like libs/); instead scripts/fetch_mpv_aar.sh
    // downloads mpv-android-lib-libdovi.aar from the `mpv-libdovi-v1` GitHub
    // release, verifies it against a digest pinned in the script, and checks
    // every 64-bit .so it carries for 16 KB page alignment - and both CI
    // workflows run that script before building. The release workflow's
    // APK-level check re-verifies the packaged libraries on every release.
    //
    // Note ALSO that the AAR declares minSdk 21, below the app's floor of 26, so
    // the manifest needs no tools:overrideLibrary.
    //
    val mpvAar = file("libs/mpv-android-lib-libdovi.aar")
    if (!mpvAar.isFile) {
        throw GradleException(
            "The MPV engine AAR is missing at ${mpvAar.path}. Run " +
                "scripts/fetch_mpv_aar.sh (it downloads " +
                "mpv-android-lib-libdovi.aar and verifies its sha256), or drop " +
                "the file there from a previous build. The app cannot compile " +
                "without an MPV library: src/mpvrites/.../MpvBackend.kt imports " +
                "is.xyz.mpv.MPV from this AAR."
        )
    }
    implementation(files(mpvAar))
    implementation(libs.androidx.recyclerview)
    // Pinned to the COMMIT behind tag v0.26.4 (43f8e6ebeef4…, full hash
    // 43f8e6ebeef469db7c5328714bc5f33c9f06f092), not the tag itself: tags are
    // mutable, so "v0.26.4" can silently resolve to different code than the
    // build that was reviewed and shipped. JitPack resolves the commit prefix;
    // NewPipeExtractor is GPLv3, see THIRD_PARTY_NOTICES.md.
    implementation(libs.newpipe.extractor)


    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.room.ktx)

    // 2.12.0 declares minSdk 24, which the app's floor (26) clears; below 24
    // the manifest merger rejects the whole build ("uses-sdk: minSdkVersion 23
    // cannot be smaller than version 24 declared in library
    // [androidx.work:work-runtime-ktx:2.12.0]").
    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.coil.compose)
    implementation(libs.coil.core)
    implementation(libs.coil.network.okhttp)
    // SVG badge art: several popular KB-compatible badge packs serve chips
    // as .svg, which base Coil cannot decode — without this those badges
    // render blank.
    implementation(libs.coil.svg)

    when (desugarMode) {
        "off" -> Unit
        "minimal" -> coreLibraryDesugaring(libs.desugar.jdk.libs)
        else -> coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
    }

    // JVM unit tests (KidsMode rating matrix, catalog invariants).
    testImplementation(libs.junit)
    // The real org.json, not android.jar's stub. isReturnDefaultValues makes the
    // stub return nulls, so the OpenSubtitles tests would assert the failure
    // path of every response instead of the parse they are there for. Test
    // scope only: the app itself still uses the platform's org.json.
    testImplementation(libs.json)

    // Room migration tests (see data/history): MigrationTestHelper drives a
    // real SQLite database through a Migration and validates the result
    // against the exported schema - the one class of test the JVM-only suite
    // could not reach, and the gap that let the watch-history schema sit one
    // version bump away from being dropped unnoticed.
    testImplementation(libs.androidx.room.testing)
    // ...and Robolectric is what supplies the Android runtime room-testing and
    // MigrationTestHelper's instrumentation need, so it stays a UNIT test: no
    // device, no emulator, no androidTest variant, run by the same
    // `./gradlew testDebugUnitTest` gate as everything else.
    // Robolectric picks the SDK it emulates from the app's target SDK (35), not
    // from compileSdk (37), so it needs a release that ships an android-all jar
    // for 35 - 4.14 was the floor for that, and 4.17 is the current line.
    testImplementation(libs.robolectric)
    // Compose UI tests for the TV Library focus walk (Batch C). Compose Rule
    // runs under Robolectric in this module's JVM test gate; the manifest
    // artifact supplies the ComponentActivity the rule hosts.
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.test.core.ktx)
    // TestNavHostController (spec 2026-11-30, production-chip Back): the
    // drill-down returnTo contract test navigates a real graph through the
    // real type-safe route string, so the route carriage itself is exercised
    // rather than only the JSON codec's two halves.
    testImplementation(libs.androidx.navigation.testing)
    debugImplementation(libs.androidx.compose.ui.tooling.debug)

    // LeakCanary, debug builds only. The two player activities are 3k-10k lines
    // with hand-rolled coroutine scopes and engine handoffs - the exact shape
    // that leaks - and it catches what a JVM unit-test suite structurally
    // cannot (a retained Activity/Context once the screen is gone). It
    // auto-installs from its own provider, so no app code changes, and being
    // debugImplementation means nothing ships in release.
    debugImplementation(libs.leakcanary.android)
}

// ── Native ASS / Dolby Vision: fail a LOCAL release build too ─────────────
//
// Both JNI families live in app/src/main/jniLibs/<abi>/ and are produced by
// scripts/build_libass.sh and scripts/build_dovi.sh (gitignored, like every
// other built binary here). CI hard-gates both - a run that did not produce
// them is a failed release - but a locally built release APK had no such gate,
// so it shipped without them and BOTH fallbacks masked it: ASS/SSA typesetting
// silently flattened to Media3's SSA decoder, and the Dolby Vision RPU rewrite
// fell back to the Kotlin parser the MediaTek decoder stalls on.
//
// Wired to preReleaseBuild rather than to configuration time on purpose: a
// debug build legitimately runs on those fallbacks (and an emulator has no
// reason to carry either library), so failing `assembleDebug` here would be
// wrong. The release APK and AAB are what must never be built without them.
// The directory is resolved per task (a plain local File), so the action below
// captures THAT rather than the build script: the configuration cache refuses
// a task action holding a reference to the script, and a release build would
// then lose its cache entry every time.
//
// m30: this covers the three jniLibs files only. The mpv AAR's .so files, the
// FFmpeg extension's libffmpegJNI.so and sentry-native's libraries come from
// dependencies, so they do not exist in a directory a configuration-time check
// can read - and after packaging they are already inside the artifact. The gate
// for those is the workflow's packaged-APK/AAB scan ("Verify 16 KB page
// alignment of native libraries"), which globs every *.so in both artifacts.
// A LOCAL release build is therefore not alignment-checked for them: use CI for
// anything that will be published.
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    val jniLibsRoot = file("src/main/jniLibs")
    doFirst {
        val required = mapOf(
            "libassjni.so" to "bash scripts/build_libass.sh",
            "libdovi.so" to "bash scripts/build_dovi.sh",
            "libdovi_bridge.so" to "bash scripts/build_dovi.sh"
        )
        // The two ABIs a release actually ships (see the release ndk block).
        val abis = listOf("arm64-v8a", "armeabi-v7a")
        val missing = required.flatMap { (lib, script) ->
            abis.filterNot { abi ->
                File(jniLibsRoot, "$abi/$lib").isFile
            }.map { abi -> "$abi/$lib (build with $script)" }
        }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "This release build is missing native libraries the release APK " +
                    "must not ship without:\n  " + missing.joinToString("\n  ") +
                    "\nWithout libassjni.so, ASS/SSA typesetting silently flattens " +
                    "on the ExoPlayer engine; without libdovi, the Dolby Vision " +
                    "RPU rewrite falls back to the parser the MediaTek decoder " +
                    "stalls on (P7 -> 8.1 renders as audio over a black screen). " +
                    "Build the libraries, or use assembleDebug for a build that " +
                    "may fall back."
            )
        }
    }
}

// The Play-build manifest overlay (see `playBuild` above). Added last, so it
// has the highest priority in manifest merging: the `tools:node="remove"`
// lines in it drop REQUEST_INSTALL_PACKAGES from the merged manifest for the
// Play build only. Without `-PplayBuild` this block adds nothing and the
// release manifest is unchanged.
androidComponents {
    // AGP 9 does not build a unit-test component for a MINIFIED variant unless
    // it is asked for, so `testReleaseUnitTest` did not exist at all and CI's
    // release-variant gate failed on "task not found" instead of running the
    // suite. The gate exists because a reflective Moshi adapter works in a
    // debug build and can throw in a release one; the opt-in is what makes the
    // task real. `enableUnitTest` is on the application variant builder here,
    // which is the type this module's variants are.
    beforeVariants(selector().withBuildType("release")) { variantBuilder ->
        (variantBuilder as? com.android.build.api.variant.HasUnitTestBuilder)
            ?.enableUnitTest = true
    }
    onVariants { variant ->
        if (playBuild) {
            variant.sources.manifests.addStaticManifestFile(
                "src/play/AndroidManifest.xml"
            )
        }
    }
}

// ── The benchmark copy uploads no mapping to Sentry ───────────────────────
//
// `benchmark` is `initWith(release)`, so it inherits the release wiring above -
// and that includes uploadSentryProguardMappings/uploadSentryNativeSymbols. On
// a host without SENTRY_AUTH_TOKEN the plugin does not skip them, it fails the
// build: the first CI benchmark run (2026-12-07) assembled the APK, then died
// on "Auth token is required for this request" in both upload tasks, and the
// emulator step never started.
//
// The token is the wrong fix even where it exists: a benchmark build is never
// shipped and never reports a crash, so its mapping and symbol table would only
// invent a Sentry version nobody's stack trace points at. Disable the pair for
// this build type alone - the release uploads are untouched, which is the whole
// point of matching the task name instead of the `sentry {}` block, since that
// block is project-wide.
tasks.matching {
    it.name.startsWith("uploadSentry") && it.name.endsWith("Benchmark")
}.configureEach { enabled = false }

// ── F15 Kotlin intrinsics strip (release-shaped variants only) ───────────
//
// Remove the Kotlin parameter/call/receiver assertion checks from release
// bytecode. They are developer checks for Java-interop nullability, not app
// behaviour; stripping them trims dex. Debug keeps them for readable crashes.
// Measure the release dex before/after in CI (the buildweight line) and keep
// this only if it is material.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (name.startsWith("compileRelease") || name.startsWith("compileBenchmark")) {
        compilerOptions {
            freeCompilerArgs.addAll(
                "-Xno-param-assertions",
                "-Xno-call-assertions",
                "-Xno-receiver-assertions"
            )
        }
    }
}

// TEMP diagnose unit-test hang: show each test as it starts.
tasks.withType<Test>().configureEach {
    testLogging {
        events("started", "passed", "failed")
    }
}
