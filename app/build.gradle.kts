plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.google.services)
  alias(libs.plugins.firebase.crashlytics)
}

android {
  namespace = "com.aria.stream"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aria.stream"
    minSdk = 24
    targetSdk = 36
    // Version ladder (do not improvise numbers here):
    // - The shipped stable 1.5.0 uses the legacy code 11500, so its stable
    //   code is 11500000: above every 1.4.47 beta (max 11447999), so it
    //   installs over them without an uninstall.
    // - A beta build (CI passes ARIA_BETA_SEQ/ARIA_BETA_BRANCH for every
    //   non-release build) is named "<base>-beta.<run number>" and coded
    //   legacy * 1000 + min(run number, 999): above the shipped stable, so
    //   it installs over it, and below the next stable, so the next stable
    //   installs over every beta without an uninstall. Equal codes between
    //   late betas are fine; Android allows reinstalling the same code.
    // - Merging to stable: bump baseVersionName/baseLegacyCode to the next
    //   release (1.5.1 -> 11501) and build with [release]. Release builds
    //   get no beta env, so the beta suffix and branch vanish on their own,
    //   and the stable code becomes legacy * 1000, above every beta of the
    //   previous base. Any other next-stable name must still use a legacy
    //   code of at least 11501.
    val baseVersionName = "1.5.0"
    val baseLegacyCode = 11500
    val betaSeq = System.getenv("ARIA_BETA_SEQ")?.toIntOrNull()
    val betaBranch = System.getenv("ARIA_BETA_BRANCH")?.takeIf { it.isNotBlank() }
    val isBeta = betaSeq != null && betaBranch != null
    versionCode = if (isBeta) baseLegacyCode * 1000 + minOf(betaSeq!!, 999)
                  else baseLegacyCode * 1000
    versionName = if (isBeta) "$baseVersionName-beta.$betaSeq" else baseVersionName
    buildConfigField("boolean", "IS_BETA", isBeta.toString())
    buildConfigField("String", "BETA_BRANCH", "\"${if (isBeta) betaBranch else ""}\"")

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    val tmdbApiKey = System.getenv("TMDB_API_KEY") ?: project.findProperty("tmdb.api.key") as? String ?: ""
    val subdlApiKey = System.getenv("SUBDL_API_KEY") ?: project.findProperty("subdl.api.key") as? String ?: ""
    val opensubtitlesApiKey = System.getenv("OPENSUBTITLES_API_KEY") ?: project.findProperty("opensubtitles.api.key") as? String ?: ""
    buildConfigField("String", "TMDB_API_KEY", "\"${tmdbApiKey}\"")
    buildConfigField("String", "SUBDL_API_KEY", "\"${subdlApiKey}\"")
    buildConfigField("String", "OPENSUBTITLES_API_KEY", "\"${opensubtitlesApiKey}\"")
  }

  signingConfigs {
    // The release build is signed with the debug keystore that lives in the repo,
    // so its signature matches the debug APKs already installed: an update, never
    // an uninstall. Swap in a real upload key before publishing to a store.
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      // Drop resources no code path reaches; minification only covers code.
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("debugConfig")
      // Upload the mapping file so a release stack trace comes back readable.
      configure<com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension> {
        mappingFileUploadEnabled = true
      }
    }
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }


  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  // The app ships Arabic and English only; every other translation that the
  // libraries bundle is dead weight in the APK.
  androidResources {
    localeFilters += listOf("ar", "en")
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  lint {
    abortOnError = true
    warningsAsErrors = false
    // CI runs lintDebug explicitly; do not make assembleRelease repeat it.
    checkReleaseBuilds = false
  }
}

// Screenshot rendering has its own Roborazzi workflow/task. The ordinary unit
// test task guards logic and must not fail because golden images are absent.
val roborazziRequested = gradle.startParameter.taskNames.any {
  it.contains("Roborazzi", ignoreCase = true)
}
tasks.matching { it.name == "testDebugUnitTest" }.configureEach {
  if (!roborazziRequested && this is org.gradle.api.tasks.testing.Test) {
    exclude("**/AppMenuScreenshotsTest.class")
  }
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  debugImplementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.dash)
  implementation(libs.androidx.media3.hls)
  implementation(libs.androidx.media3.ui)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.converter.moshi)
  implementation(libs.firebase.auth)
  implementation(libs.firebase.firestore)
  implementation(libs.firebase.crashlytics)
  implementation(libs.androidx.credentials)
  implementation("androidx.documentfile:documentfile:1.0.1")
  implementation(libs.androidx.credentials.play.services.auth)
  implementation(libs.googleid)
  // implementation(libs.firebase.ai)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // CloudStream extension host (feature branch): HTML parsing, the JSON
  // mapper extensions expect, and the kotlinx Json instance they reference.
  implementation(libs.jsoup)
  implementation(libs.jackson.databind)
  implementation(libs.jackson.module.kotlin)
  implementation(libs.kotlinx.serialization.json)
  // implementation(libs.play.services.location)
  implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}
