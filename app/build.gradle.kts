// Load local.properties for API keys
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.roborazzi)
}

// Load local.properties for API keys
val localProperties =
    Properties().apply {
        val localPropertiesFile = rootProject.file("local.properties")
        if (localPropertiesFile.exists()) {
            load(localPropertiesFile.inputStream())
        }
    }

// Declared once so archiveReleaseMapping below names the archived mapping file after the
// exact version it deobfuscates. Without the matching mapping.txt a release stack trace
// cannot be read back, so these two must never drift apart.
val appVersionCode = 4847
val appVersionName = "4.8.47"

android {
    namespace = "me.avinas.tempo"
    compileSdk = 37

    signingConfigs {
        create("release") {
            val keystoreFile = localProperties.getProperty("STORE_FILE")
            if (keystoreFile != null) {
                storeFile = file(keystoreFile)
                storePassword = localProperties.getProperty("STORE_PASSWORD")
                keyAlias = localProperties.getProperty("KEY_ALIAS")
                keyPassword = localProperties.getProperty("KEY_PASSWORD")
            }
        }
    }

    defaultConfig {
        applicationId = "me.avinas.tempo"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Unit tests execute real Android-library code paths (e.g. Room Migration
        // objects that log via android.util.Log); return defaults instead of
        // throwing "not mocked" for framework calls that don't affect test logic.
        testOptions {
            unitTests.isReturnDefaultValues = true
            // Roborazzi renders composables on the JVM through Robolectric, which
            // needs the merged resources (theme attrs, bundled fonts) and manifest.
            unitTests.isIncludeAndroidResources = true
            unitTests.all {
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
            }
        }

        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"${localProperties.getProperty("SPOTIFY_CLIENT_ID", "")}\"")
        buildConfigField("String", "SPOTIFY_REDIRECT_URI", "\"tempo://spotify-callback\"")
        buildConfigField(
            "String",
            "MUSICBRAINZ_USER_AGENT",
            "\"Tempo/$versionName (https://github.com/avinaxhroy/Tempo; avinashroy.bh@gmail.com)\"",
        )
        buildConfigField("Long", "MUSICBRAINZ_RATE_LIMIT_MS", "1000L")
        buildConfigField("String", "LASTFM_API_KEY", "\"${localProperties.getProperty("LASTFM_API_KEY", "")}\"")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"${localProperties.getProperty("GOOGLE_WEB_CLIENT_ID", "")}\"")

        // Anonymous app-health analytics. The endpoint is deliberately NOT committed: a blank
        // endpoint makes AnalyticsGate report the build as unconfigured, so anyone building
        // Tempo from source gets a tracker-free app with no extra flags. Debug builds never
        // report either, unless ANALYTICS_DEBUG_PREVIEW=true is set locally to preview the
        // Home notice and Settings toggle in a debug build.
        //
        // ANALYTICS_ENDPOINT is the full URL batches are POSTed to, e.g.
        // `https://eu.i.posthog.com/batch/`. ANALYTICS_TOKEN is that PostHog project's token.
        // Both are read at build time and ship in the APK; a blank endpoint is what keeps a
        // from-source build inert.
        buildConfigField("String", "ANALYTICS_ENDPOINT", "\"${localProperties.getProperty("ANALYTICS_ENDPOINT", "")}\"")
        buildConfigField("String", "ANALYTICS_TOKEN", "\"${localProperties.getProperty("ANALYTICS_TOKEN", "")}\"")
        buildConfigField("boolean", "ANALYTICS_DEBUG_PREVIEW", "${localProperties.getProperty("ANALYTICS_DEBUG_PREVIEW", "false")}")
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            isShrinkResources = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    bundle {
        language {
            enableSplit = true
        }
        density {
            enableSplit = true
        }
        abi {
            enableSplit = true
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xannotation-default-target=param-property")
        }
    }

    packaging {
        resources {
            excludes += "META-INF/*"
        }
        jniLibs {
            useLegacyPackaging = false
            // The app builds no native code: every .so here comes prebuilt inside an AAR. AGP
            // matches these patterns against the archive path ("lib/<abi>/<file>.so"), so plain
            // file names never match and the strip task warns every release. Keeping **/*.so
            // says outright that the shipped libraries go out as their authors built them, which
            // also avoids requiring a multi-GB NDK install just to run stripReleaseDebugSymbols.
            keepDebugSymbols += "**/*.so"
        }
    }

    lint {
        // Tempo has a large historical lint backlog. Keep generating the full
        // report, while CI below fails on lint errors introduced by changed files.
        abortOnError = false
        checkReleaseBuilds = false
    }

    androidResources {
        localeFilters += setOf("en", "fr", "de", "hu", "pt", "ru", "es", "zh")
    }
}

ksp {
    arg("dagger.formatGeneratedSource", "disabled")
    arg("dagger.fastInit", "enabled")
    arg("correctErrorTypes", "true")
    // Export Room schema to schemas/ so Room validates entity definitions against migrations at
    // compile time. Commit these JSON files — a schema mismatch will fail the build before
    // it can ever reach a user and trigger a crash.
    arg("room.schemaLocation", "$projectDir/schemas")
}

// R8 obfuscates release stack traces. The anonymous crash signature Tempo reports contains
// only an obfuscated class name plus one frame with a line number, so it is readable only
// with the mapping.txt for that exact version.
//
// Run this after assembleRelease / bundleRelease and before shipping, then copy the result
// somewhere durable — `mappings/` is gitignored, and without the file the crash reports are
// unreadable and you would have to fall back to Play Console Android vitals.
val releaseMappingArchiveName = "mapping-$appVersionName-$appVersionCode.txt"

tasks.register<Copy>("archiveReleaseMapping") {
    group = "release"
    description = "Archives the release R8 mapping file as mappings/mapping-<version>.txt for deobfuscating crash reports."
    // Lazy match rather than a hardcoded name: resolves to nothing if the release variant
    // is ever removed, instead of failing configuration.
    dependsOn(tasks.matching { it.name == "minifyReleaseWithR8" })
    from(layout.buildDirectory.file("outputs/mapping/release/mapping.txt"))
    into(rootProject.layout.projectDirectory.dir("mappings"))
    // Passed as arguments rather than a rename lambda: a closure here would capture the
    // build script instance and break the configuration cache.
    rename("mapping.txt", releaseMappingArchiveName)
}

dependencies {
    implementation(libs.kotlin.stdlib)
    implementation(libs.media3.exoplayer)
    implementation(libs.androidx.core.ktx)

    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.appcompat:appcompat:1.7.0")

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling)
    implementation(libs.compose.activity)

    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    // Bundled modern SQLite: the framework SQLite on API 26-33 is built without
    // JSON1, so json_each/json_extract in DAO queries fail on Android 8-13.
    implementation(libs.sqlite.bundled)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)

    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.moshi)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    implementation(libs.coil)
    implementation(libs.coil.core)
    implementation(libs.coil.network.okhttp)

    implementation(libs.work.runtime.ktx)

    implementation(libs.mpandroidchart)
    implementation(libs.vico.compose)

    implementation(libs.palette.ktx)

    implementation(libs.hilt.work)
    ksp("androidx.hilt:hilt-compiler:1.2.0")

    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)

    implementation(libs.navigation.compose)
    implementation(libs.hilt.lifecycle.viewmodel.compose)

    implementation(libs.datastore.preferences)

    implementation(libs.moshi.kotlin)
    ksp(libs.moshi.codegen)

    implementation(libs.credentials)
    implementation(libs.credentials.play.services.auth)
    implementation(libs.googleid)

    implementation(libs.google.api.client) {
        exclude(group = "org.apache.httpcomponents")
    }
    implementation(libs.google.api.drive) {
        exclude(group = "org.apache.httpcomponents")
    }
    implementation(libs.google.http.client)

    implementation(libs.play.services.auth)
    implementation(libs.play.services.coroutines)

    implementation(libs.play.review)
    implementation(libs.play.review.ktx)

    // Desktop Satellite: Ktor CIO (local HTTP + WebSocket server) + ZXing QR decoding + CameraX scanning
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    implementation("com.google.zxing:core:3.5.3")
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.sqlite.jdbc)
    testImplementation(libs.robolectric)
    testImplementation(libs.coil.test)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.espresso.core)

    implementation(libs.profileinstaller)
}

configurations.all {
    if (name.contains("hiltAnnotationProcessor")) {
        exclude(group = "com.squareup.moshi", module = "moshi-kotlin-codegen")
    }
}
