import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * TMDB credentials are optional during bootstrap and are never committed.
 * Resolution order:
 * 1. Gradle property (e.g. -PTMDB_READ_ACCESS_TOKEN=... or gradle.properties)
 * 2. Environment variable TMDB_READ_ACCESS_TOKEN
 * 3. local.properties key TMDB_READ_ACCESS_TOKEN (machine-local, gitignored)
 *
 * The value is exposed via BuildConfig only. It is not logged or bundled into
 * source/resources. A client-side token remains extractable from an APK; this
 * only avoids committing it to version control.
 */
val tmdbReadAccessToken: String = run {
    val fromGradleProperty = providers.gradleProperty("TMDB_READ_ACCESS_TOKEN").orNull
    val fromEnvironment = providers.environmentVariable("TMDB_READ_ACCESS_TOKEN").orNull
    val localPropertiesFile = rootProject.file("local.properties")
    val localProperties = Properties().apply {
        if (localPropertiesFile.exists()) {
            localPropertiesFile.inputStream().use { load(it) }
        }
    }
    val fromLocalProperties = localProperties.getProperty("TMDB_READ_ACCESS_TOKEN")
    (fromGradleProperty ?: fromEnvironment ?: fromLocalProperties ?: "").trim()
}

if (tmdbReadAccessToken.isEmpty()) {
    logger.lifecycle("TMDB_READ_ACCESS_TOKEN is not configured (optional for bootstrap).")
} else {
    logger.lifecycle("TMDB_READ_ACCESS_TOKEN is configured.")
}

val escapedTmdbToken = tmdbReadAccessToken
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

android {
    namespace = "com.cineflow.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.cineflow.app"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Empty when not configured; later milestones may treat this as unavailable.
        buildConfigField("String", "TMDB_READ_ACCESS_TOKEN", "\"$escapedTmdbToken\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)

    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // Media3 native player foundation (M1.7.5.1) - no playback wiring/source handoff/UI in this milestone.
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)

    // AndroidX WebKit for early document-start observation and origin-restricted web message delivery (M1.7.6.4.4).
    implementation(libs.androidx.webkit)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
