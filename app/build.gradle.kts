import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

// Release signing: CI passes the key through NZBPLUS_* environment variables; locally it is read
// from ~/.android/nzbplus-release.properties (storeFile, storePassword, keyAlias, keyPassword).
val releaseSigning: Map<String, String>? = run {
  val env = System.getenv()
  if (env["NZBPLUS_KEYSTORE_FILE"] != null) {
    return@run mapOf(
      "storeFile" to env.getValue("NZBPLUS_KEYSTORE_FILE"),
      "storePassword" to env.getValue("NZBPLUS_KEYSTORE_PASSWORD"),
      "keyAlias" to env.getValue("NZBPLUS_KEY_ALIAS"),
      "keyPassword" to env.getValue("NZBPLUS_KEY_PASSWORD"),
    )
  }
  val file = File(System.getProperty("user.home"), ".android/nzbplus-release.properties")
  if (!file.exists()) return@run null
  val props = Properties().apply { file.inputStream().use(::load) }
  props.stringPropertyNames().associateWith { props.getProperty(it) }
}

// Gift-code unlock: only a PBKDF2 hash (pbkdf2-sha256$<iterations>$<base64 salt>$<base64 hash>) goes into
// BuildConfig.UNLOCK_HASH, never the code. CI passes it as NZBPLUS_UNLOCK_HASH; locally it is `unlockHash=` in
// ~/.android/nzbplus-release.properties. Empty disables gift codes. The value is never logged.
val unlockHash: String = run {
  val fromEnv = System.getenv("NZBPLUS_UNLOCK_HASH")?.trim().orEmpty()
  val value = fromEnv.ifEmpty {
    val file = File(System.getProperty("user.home"), ".android/nzbplus-release.properties")
    if (!file.exists()) "" else Properties().apply { file.inputStream().use(::load) }.getProperty("unlockHash")?.trim().orEmpty()
  }
  val format = Regex("pbkdf2-sha256\\$[0-9]{1,8}\\$[A-Za-z0-9+/=]+\\$[A-Za-z0-9+/=]+")
  if (value.isNotEmpty() && !format.matches(value)) {
    throw GradleException("NZBPLUS_UNLOCK_HASH / unlockHash is not in the format pbkdf2-sha256\$<iterations>\$<salt>\$<hash>")
  }
  value
}

android {
  namespace = "nl.milzor.nzbplus"
  compileSdk = 37
  defaultConfig {
    applicationId = "nl.milzor.nzbplus"
    minSdk = 29
    targetSdk = 37
    versionCode = 3
    versionName = "0.0.3"
    // par2 and unrar (jniLibs) exist only for these ABIs; without the filter a device could pick
    // armeabi-v7a/x86 from a dependency and end up without them.
    ndk {
      abiFilters += listOf("arm64-v8a", "x86_64")
    }
    buildConfigField("String", "UNLOCK_HASH", "\"$unlockHash\"")
  }

  signingConfigs {
    releaseSigning?.let { key ->
      create("release") {
        storeFile = file(key.getValue("storeFile"))
        storePassword = key.getValue("storePassword")
        keyAlias = key.getValue("keyAlias")
        keyPassword = key.getValue("keyPassword")
      }
    }
  }

  buildTypes {
    release {
      signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
      // R8 full mode + resource shrinking. Libraries (kotlinx.serialization, DataStore, WorkManager,
      // Compose, Play Billing) ship their own consumer keep rules; see proguard-rules.pro.
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  // Translations: English (default), Dutch, German and French. Keeps library translations for other
  // languages out of the APK; res/xml/locales_config.xml lists the same set for the per-app language.
  androidResources {
    localeFilters += listOf("en", "nl", "de", "fr")
  }
  // The in-app language setting needs every translation on the device, so no language splits.
  bundle {
    language {
      enableSplit = false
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
    // libpar2.so and libunrar.so are executables; they must be extracted to nativeLibraryDir
    // so they can be started with ProcessBuilder.
    jniLibs {
      useLegacyPackaging = true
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

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // NZB+ core engine and app libraries
  implementation(project(":core"))
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.documentfile)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3.adaptive.navigation.suite)

  // Google Play Billing (subscription nzbplus_premium)
  implementation(libs.play.billing.ktx)
  implementation(libs.androidx.fragment)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)
}
