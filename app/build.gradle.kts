import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

// Values come from (first match wins): -Pkey=..., env var, then local.properties (git-ignored).
val localProps = Properties().apply {
  rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun prop(key: String, env: String? = null): String? =
  (project.findProperty(key) as String?)
    ?: env?.let { System.getenv(it) }
    ?: localProps.getProperty(key)

/** "1.2.3" (or "1.2.3-rc1") -> 10203; each part must be 0-99. */
fun versionCodeOf(name: String): Int {
  val parts = name.substringBefore('-').split('.').map {
    it.toIntOrNull()?.takeIf { n -> n in 0..99 }
      ?: throw GradleException("versionName $name is not MAJOR.MINOR.PATCH with parts 0-99")
  }
  require(parts.size in 1..3) { "versionName $name is not MAJOR.MINOR.PATCH" }
  val (ma, mi, pa) = parts + List(3 - parts.size) { 0 }
  return maxOf(1, ma * 10000 + mi * 100 + pa)
}

android {
  namespace = "io.github.kittyrole.nfc"
  compileSdk = 36
  defaultConfig {
    applicationId = "io.github.kittyrole.nfc"
    minSdk = 31
    targetSdk = 36
    // CI passes -PversionName=1.2.3 from the git tag; versionCode is derived from it.
    versionName = prop("versionName") ?: "1.0"
    versionCode = prop("versionCode")?.toInt() ?: versionCodeOf(versionName!!)
  }

  signingConfigs {
    // CI uses env vars (see .github/workflows/release.yml); locally use local.properties.
    prop("release.storeFile", "KEYSTORE_FILE")?.let { path ->
      create("release") {
        storeFile = file(path.replaceFirst("~", System.getProperty("user.home")))
        storePassword = prop("release.storePassword", "KEYSTORE_PASSWORD")
          ?: prop("release.storePasswordFile")?.let {
            file(it.replaceFirst("~", System.getProperty("user.home"))).readText().trim()
          }
        keyAlias = prop("release.keyAlias", "KEY_ALIAS")
        keyPassword = prop("release.keyPassword", "KEY_PASSWORD") ?: storePassword
      }
    }
  }

  androidResources {
    // Keep only the locales we actually ship translations for.
    localeFilters += listOf("en", "zh-rTW", "zh-rCN", "ja", "ko", "es", "pt-rBR", "de", "fr", "ru", "vi", "th")
  }

  buildTypes {
    debug {
      // Installs next to the release app.
      applicationIdSuffix = ".debug"
    }
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      signingConfigs.findByName("release")?.let { signingConfig = it }
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = true
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.appcompat)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Persistence + serialization
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.kotlinx.serialization.json)

  // App lock (fingerprint / device credential)
  implementation(libs.androidx.biometric)

  // Home-screen widget (Jetpack Glance)
  implementation(libs.androidx.glance.appwidget)
  implementation(libs.androidx.glance.material3)

  // Shizuku (optional privileged WRITE_SECURE_SETTINGS grant path)
  implementation(libs.shizuku.api)
  implementation(libs.shizuku.provider)

  // Local tests: jUnit, coroutines
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
}
