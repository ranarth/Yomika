import java.util.Properties

plugins {
    // AGP 9.4 has built-in Kotlin support: org.jetbrains.kotlin.android must
    // NOT be applied (it errors). Kotlin version still mirrored from core via
    // the version catalog for the compiler used under the hood.
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}


// Release signing is supplied by CI/localPropertiesFilePath. Plain local
// builds stay unsigned rather than silently inventing a key.
val signingProperties = Properties().apply {
    val path = providers.gradleProperty("localPropertiesFilePath").orNull
    if (path != null) {
        val file = file(path)
        if (file.isFile) file.inputStream().use(::load)
    }
}

// The only number to bump on a release: MAJOR.MINOR.PATCH, optionally with a
// suffix ("1.0.0-rc1"). versionCode is derived from it, so the two can never
// disagree; a prerelease keeps the code of its final build, which only matters
// for sideloaded builds (GitHub releases, never Play).
val appVersionName = "1.3.4a"

// MAJOR*100000 + MINOR*1000 + PATCH*10 + letter (a = 1), so a letter
// release sorts after its plain patch and before the next one:
// 1.3.4 -> 103040, 1.3.4a -> 103041, 1.3.5 -> 103050.
val appVersionCode = appVersionName.substringBefore('-').split('.').let { parts ->
    fun part(index: Int) = parts.getOrNull(index).orEmpty().takeWhile(Char::isDigit).toIntOrNull() ?: 0
    val letter = parts.getOrNull(2).orEmpty().dropWhile(Char::isDigit).firstOrNull()
        ?.let { it.lowercaseChar() - 'a' + 1 } ?: 0
    part(0) * 100_000 + part(1) * 1_000 + part(2) * 10 + letter.coerceIn(0, 9)
}

android {
    // Mirrored from MiruTime-Core android block (namespace differs: app).
    namespace = "ranarth.yomika.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "ranarth.yomika.app"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Short commit + build type are shown in About so a tester can name
        // the exact build. Release CI has a clean checkout; local builds too.
        val gitCommit = providers.exec {
            commandLine("git", "rev-parse", "--short", "HEAD")
        }.standardOutput.asText.get().trim().ifBlank { "dev" }
        buildConfigField("String", "GIT_COMMIT", "\"$gitCommit\"")
        // MyAnimeList OAuth client id (Mihon-style: own registered app,
        // type android, redirect yomika://myanimelist-auth; no secret).
        // Public client id of the registered Yomika app (android + PKCE,
        // no secret); -PMAL_CLIENT_ID=... or env can still override it.
        val malClientId = providers.gradleProperty("MAL_CLIENT_ID").orNull
            ?: System.getenv("MAL_CLIENT_ID")
            ?: "b2c48be88b00be052e53f6bff86a2b36"
        buildConfigField("String", "MAL_CLIENT_ID", "\"$malClientId\"")
        // AniList OAuth client id (implicit grant, redirect
        // yomika://anilist-auth; no secret). Public client id of the
        // registered Yomika app; -PANILIST_CLIENT_ID=... or env can
        // still override it, and a client id pasted in Tracker settings
        // takes precedence over this default.
        val anilistClientId = providers.gradleProperty("ANILIST_CLIENT_ID").orNull
            ?: System.getenv("ANILIST_CLIENT_ID")
            ?: "61586"
        buildConfigField("String", "ANILIST_CLIENT_ID", "\"$anilistClientId\"")
        // MangaBaka OAuth client id (authorization code + PKCE, public
        // native client, redirect yomika://mangabaka-auth; no secret).
        // Public client id of the registered Yomika app;
        // -PMANGABAKA_CLIENT_ID=... or env can still override it, and a
        // client id pasted in Tracker settings takes precedence.
        val mangabakaClientId = providers.gradleProperty("MANGABAKA_CLIENT_ID").orNull
            ?: System.getenv("MANGABAKA_CLIENT_ID")
            ?: "VPUJZjDScaNQTGmmsMDxXKWeoOizwkFd"
        buildConfigField("String", "MANGABAKA_CLIENT_ID", "\"$mangabakaClientId\"")
        // Comick OAuth client id (authorization code + PKCE, public
        // native client, redirect ranarth.yomika.app:/comick-auth; no
        // secret). Public client id of the registered Yomika app;
        // -PCOMICK_CLIENT_ID=... or env can still override it, and a
        // client id pasted in Tracker settings takes precedence.
        val comickClientId = providers.gradleProperty("COMICK_CLIENT_ID").orNull
            ?: System.getenv("COMICK_CLIENT_ID")
            ?: "qwUfJCOVzzHAOfDniAXpDCFQWnjXnULR"
        buildConfigField("String", "COMICK_CLIENT_ID", "\"$comickClientId\"")
        // Bangumi OAuth client id (authorization code, redirect
        // yomika://bangumi-auth). Public client id of the registered
        // Yomika app; -PBANGUMI_CLIENT_ID=... or env can still override
        // it, and a client id pasted in Tracker settings takes
        // precedence. The client secret is never committed: release /
        // debug workflows pass it from the BANGUMI_CLIENT_SECRET Actions
        // secret (see the env list below), so login works directly like
        // Mihon; a secret pasted in Tracker settings still overrides it.
        val bangumiClientId = providers.gradleProperty("BANGUMI_CLIENT_ID").orNull
            ?: System.getenv("BANGUMI_CLIENT_ID")
            ?: "bgm81376b2f07e1452fe"
        buildConfigField("String", "BANGUMI_CLIENT_ID", "\"$bangumiClientId\"")
        // Hikka OAuth client id (app reference, redirect
        // yomika://hikka-auth). Public client id of the registered
        // Yomika app; -PHIKKA_CLIENT_ID=... or env can still override
        // it, and a client id pasted in Tracker settings takes
        // precedence. The app key (secret) is never committed: the
        // user pastes it in Tracker settings (stored on device only).
        val hikkaClientId = providers.gradleProperty("HIKKA_CLIENT_ID").orNull
            ?: System.getenv("HIKKA_CLIENT_ID")
            ?: "da02ce8a-2ad4-4be4-bf25-0375ccee3a60"
        buildConfigField("String", "HIKKA_CLIENT_ID", "\"$hikkaClientId\"")
        // Shikimori OAuth client id (authorization code + PKCE, redirect
        // yomika://shikimori-auth). Public client id of the registered
        // Yomika app; override and pasted-id precedence as above. The
        // secret comes from the SHIKIMORI_CLIENT_SECRET Actions secret.
        val shikimoriClientId = providers.gradleProperty("SHIKIMORI_CLIENT_ID").orNull
            ?: System.getenv("SHIKIMORI_CLIENT_ID")
            ?: "34082f98f482f7ab19b42523697585daaf1dbd45f6b625b352d5773fdb4fe930"
        buildConfigField("String", "SHIKIMORI_CLIENT_ID", "\"$shikimoriClientId\"")
        listOf(
            "SHIKIMORI_CLIENT_SECRET",
            "BANGUMI_CLIENT_SECRET",
            "HIKKA_CLIENT_SECRET",
            "COMICK_CLIENT_SECRET",
        ).forEach { name ->
            val value = providers.gradleProperty(name).orNull
                ?: System.getenv(name) ?: ""
            buildConfigField("String", name, "\"$value\"")
        }
    }

    // Manga translation ships as its own APK: the engine is arm64-only and the
    // models are a ~247 MB download, so the plain build stays exactly as before.
    flavorDimensions += "edition"
    productFlavors {
        create("plain") {
            dimension = "edition"
            versionNameSuffix = ""
        }
        create("manga") {
            dimension = "edition"
            versionNameSuffix = "-manga"
            // Universal: ORT ships every ABI; the NCNN inpaint lib is arm64-only and simply
            // absent on other ABIs, where the ONNX inpaint backend is used instead. Do not
            // restrict abiFilters here, or the universal APK would be arm64-only again.
        }
    }

    buildFeatures {
        compose = true
        // Debug app labels differ from release; build-type resValue needs this.
        resValues = true
        // The real update check compares the GitHub tag with this app's
        // version; the About screen uses the same value at runtime.
        buildConfig = true
        // Isolated PDF renderer: AIDL is off by default in AGP 9.
        aidl = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    signingConfigs {
        val store = signingProperties.getProperty("storeFile")
        if (!store.isNullOrBlank()) {
            create("release") {
                storeFile = file(store)
                storePassword = signingProperties.getProperty("storePassword")
                keyAlias = signingProperties.getProperty("keyAlias")
                keyPassword = signingProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Two builds coexist on one device: the debug package and the
            // release package must not replace each other.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            resValue("string", "app_name", "Yomika Debug")
        }
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            // R8 path MUST be exercised: consumer-rules.pro ships in the AAR.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    // Per-ABI splits are opt-in through -PabiSplits=true. The flag is
    // variant-global: it applies to every variant in that invocation. CI
    // passes it only on the release build and ships the arm64 split plus the
    // universal APK (all four ABIs, for x86_64 and 32-bit-only targets).
    // Plain local and debug builds stay universal (one 4-ABI APK).
    splits {
        abi {
            isEnable = providers.gradleProperty("abiSplits")
                .map(String::toBoolean)
                .getOrElse(false)
            reset()
            include("arm64-v8a")
            isUniversalApk = true
        }
    }

    // Per-app language must work after install: a Play language split would
    // otherwise strip the translated resources on an English device.
    bundle {
        language {
            enableSplit = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // Java 8+ APIs (incl. NIO) on minSdk 26.
        isCoreLibraryDesugaringEnabled = true
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }}

dependencies {
    "mangaImplementation"(project(":manga-translate"))
    implementation(project(":ui-kit"))
    implementation(project(":core-log"))
    implementation(project(":image-loader"))
    implementation(project(":feature-tts"))
    implementation(project(":feature-reader"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.sqlite.bundled)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity.compose)
    // ProcessLifecycleOwner: the TTS overlay reacts to the whole app leaving the
    // foreground, not to one Activity stopping.
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.navigation.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.webkit)
    implementation(libs.coil.compose)
    implementation(libs.palette)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.ui)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.okhttp)
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // App unit tests exercise the real bundled SQLite driver; the Android
    // variant shipped by the app cannot load its native library on the JVM.
    testImplementation(libs.androidx.sqlite.bundled.jvm)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core.ktx)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.sqlite.bundled)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    // Monorepo project dependencies (was JitPack until the migration).
    implementation(project(":core-reader-model"))
    implementation(project(":yomika-lib"))
    implementation(project(":yomika-data"))
    implementation(project(":translator"))
}
