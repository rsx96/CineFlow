package com.cineflow.app.ui.splash

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-structure guards for the D6.10-B premium splash screen.
 *
 * The JVM unit-test source set has no Android resource runtime, so these tests read the
 * real manifest, theme, activity, catalog and build files as text. They protect the wiring
 * contract (theme references, install order, no artificial delay, dependency version), not
 * rendered visuals.
 */
class SplashConfigurationGuardTest {

    @Test
    fun `launcher activity uses the splash theme and application keeps the normal theme`() {
        val manifest = read("app/src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("android:name=\".MainActivity\""))
        assertTrue(manifest.contains("android:theme=\"@style/Theme.CineFlow.Splash\""))
        assertTrue(manifest.contains("android:theme=\"@style/Theme.CineFlow\""))
        assertFalse(manifest.contains("SplashActivity"))
    }

    @Test
    fun `splash theme uses existing background mark and restores the original theme`() {
        val themes = read("app/src/main/res/values/themes.xml")
        assertTrue(themes.contains("name=\"Theme.CineFlow.Splash\""))
        assertTrue(themes.contains("parent=\"Theme.SplashScreen\""))
        assertTrue(themes.contains("windowSplashScreenBackground"))
        assertTrue(themes.contains("@drawable/ic_launcher"))
        assertTrue(themes.contains("postSplashScreenTheme"))
        assertTrue(themes.contains("@style/Theme.CineFlow"))
    }

    @Test
    fun `splash setup has no artificial delay or extra splash surface`() {
        val themes = read("app/src/main/res/values/themes.xml")
        val activity = read("app/src/main/java/com/cineflow/app/MainActivity.kt")
        assertFalse(themes.contains("windowSplashScreenAnimationDuration"))
        assertFalse(activity.contains("setKeepOnScreenCondition"))
        assertFalse(activity.contains("SplashActivity"))
        assertFalse(activity.contains("delay("))
    }

    @Test
    fun `splash screen is installed before the activity superclass is created`() {
        val activity = read("app/src/main/java/com/cineflow/app/MainActivity.kt")
        val installIndex = activity.indexOf("installSplashScreen()")
        val superIndex = activity.indexOf("super.onCreate(")
        assertTrue("installSplashScreen() must be present", installIndex >= 0)
        assertTrue("super.onCreate(...) must be present", superIndex >= 0)
        assertTrue(
            "installSplashScreen() must appear before super.onCreate(...)",
            installIndex < superIndex,
        )
    }

    @Test
    fun `core splashscreen 1 2 0 is declared in the catalog and app build script`() {
        val catalog = read("gradle/libs.versions.toml")
        val buildScript = read("app/build.gradle.kts")
        assertTrue(catalog.contains("coreSplashscreen = \"1.2.0\""))
        assertTrue(catalog.contains("androidx-core-splashscreen"))
        assertTrue(catalog.contains("\"core-splashscreen\""))
        assertTrue(buildScript.contains("implementation(libs.androidx.core.splashscreen)"))
    }

    @Test
    fun `existing brand vector and background color resource are reused`() {
        val launcher = read("app/src/main/res/drawable/ic_launcher.xml")
        val colors = read("app/src/main/res/values/colors.xml")
        assertTrue(launcher.contains("#E50914"))
        assertTrue(launcher.contains("#0B0B0F"))
        assertTrue(colors.contains("name=\"cineflow_background\""))
        assertTrue(colors.contains("#0B0B0F"))
        assertFalse(locateRepoRoot().resolve("app/src/main/res/font").exists())
    }

    private fun read(relativePath: String): String =
        locateRepoRoot().resolve(relativePath).readText()

    private fun locateRepoRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            if (dir.resolve("app/src/main/java/com/cineflow/app/MainActivity.kt").exists()) return dir
            dir = dir.parentFile ?: return dir
        }
        return File(System.getProperty("user.dir") ?: ".")
    }
}
