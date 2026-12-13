import com.google.gms.googleservices.GoogleServicesTask
import groovy.json.JsonSlurper
import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
  id("com.google.gms.google-services")
}

val teamDebugKeystore = rootProject.file("debug.keystore")
val paymentPreviewInstall = providers.gradleProperty("paymentPreviewInstall").orNull == "true"

android {
  namespace = "com.example"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.aistudio.yaksokdm.xkzqpb"
    minSdk = 29
    targetSdk = 36
    versionCode = 5
    versionName = "1.2.1"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    if (teamDebugKeystore.exists()) {
      create("teamDebug") {
        // Development-only key shared outside Git. Never reuse it for release builds.
        storeFile = teamDebugKeystore
        storePassword = "android"
        keyAlias = "androiddebugkey"
        keyPassword = "android"
      }
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Opt-in side-by-side install when the device has a differently signed app.
      if (paymentPreviewInstall) {
        applicationIdSuffix = ".billingpreview"
      }
      manifestPlaceholders["debugApplicationClass"] = if (paymentPreviewInstall) "android.app.Application" else "com.example.YakSokApplication"
      manifestPlaceholders["paymentPreviewStandalone"] = paymentPreviewInstall.toString()
      manifestPlaceholders["normalAppEnabled"] = (!paymentPreviewInstall).toString()
      signingConfig = if (teamDebugKeystore.exists()) {
        signingConfigs.getByName("teamDebug")
      } else {
        signingConfigs.getByName("debug")
      }
    }
    create("firebaseDev") {
      initWith(getByName("debug"))
      applicationIdSuffix = ".firebasedev"
      versionNameSuffix = "-firebase-dev"
      matchingFallbacks += listOf("debug")
      manifestPlaceholders["debugApplicationClass"] = "com.example.YakSokApplication"
      manifestPlaceholders["paymentPreviewStandalone"] = "false"
      manifestPlaceholders["normalAppEnabled"] = "true"
    }
  }
  sourceSets.getByName("firebaseDev") {
    // AGP built-in Kotlin does not compile .kt files from additional Java source roots.
    kotlin.directories += "src/debug/java"
    manifest.srcFile("src/debug/AndroidManifest.xml")
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
}

// A dedicated package keeps Auth, Room, preferences and WorkManager separate from production.
// Never fall back to app/google-services.json when the development config is missing.
val firebaseDevConfig = layout.projectDirectory.file("src/firebaseDev/google-services.json")
val verifyFirebaseDevConfig = tasks.register("verifyFirebaseDevConfig") {
  val configFile = firebaseDevConfig.asFile
  inputs.files(configFile)
  doLast {
    check(configFile.isFile) { "Download example-firebase-development Android config to app/src/firebaseDev/google-services.json" }
    val json = JsonSlurper().parse(configFile) as Map<*, *>
    val project = json["project_info"] as? Map<*, *>
    check(project?.get("project_id") == "example-firebase-development") { "firebaseDev must use example-firebase-development, never production" }
    val bucket = project["storage_bucket"] as? String
    check(bucket == null || bucket in listOf("example-firebase-development.firebasestorage.app", "example-firebase-development.appspot.com")) {
      "firebaseDev Storage bucket must belong to the development project"
    }
    val clients = json["client"] as? List<*> ?: emptyList<Any>()
    check(clients.any { client ->
      val info = (client as? Map<*, *>)?.get("client_info") as? Map<*, *>
      val androidInfo = info?.get("android_client_info") as? Map<*, *>
      androidInfo?.get("package_name") == "com.aistudio.yaksokdm.xkzqpb.firebasedev"
    }) { "Register the .firebasedev Android package in the development project" }
  }
}
tasks.withType<GoogleServicesTask>().configureEach {
  if (name == "processFirebaseDevGoogleServices") {
    dependsOn(verifyFirebaseDevConfig)
    googleServicesJsonFiles.set(listOf(firebaseDevConfig.asFile))
  }
}
tasks.matching { it.name == "preFirebaseDevBuild" }.configureEach { dependsOn(verifyFirebaseDevConfig) }

// The optional standalone UI demo does not initialize Firebase or require a Firebase app registration.
tasks.matching { it.name == "processDebugGoogleServices" }.configureEach {
  if (paymentPreviewInstall) enabled = false
}

// Only the public backend URL is exposed to Android BuildConfig.
// Gemini credentials live exclusively in the Cloudflare Worker secret store.
secrets {
  propertiesFileName = "backend.properties"
  defaultPropertiesFileName = "backend.properties.defaults"
}

// Without backend.properties the secrets plugin silently uses the SERVICE_URL placeholder, and the release ships without AI.
val verifyReleaseBackendUrl = tasks.register("verifyReleaseBackendUrl") {
  val properties = rootProject.file("backend.properties")
  inputs.files(properties)
  doLast {
    val url = properties.takeIf { it.isFile }
      ?.let { file -> Properties().apply { file.inputStream().use(::load) }.getProperty("BACKEND_BASE_URL") }
    check(url != null && url.startsWith("https://") && !url.contains("SERVICE_URL", ignoreCase = true)) {
      "Create backend.properties with the production BACKEND_BASE_URL before a release build"
    }
  }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(verifyReleaseBackendUrl) }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  debugImplementation("com.android.billingclient:billing:9.1.0")
  add("firebaseDevImplementation", "com.android.billingclient:billing:9.1.0")
  // Samsung Health has no partner approval for public distribution: development builds only.
  debugImplementation(files("libs/samsung-health-data-api-1.1.0.aar"))
  add("firebaseDevImplementation", files("libs/samsung-health-data-api-1.1.0.aar"))
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.firestore)
  implementation(libs.firebase.auth)
  implementation(libs.play.services.auth)
  implementation(libs.firebase.analytics)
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
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.core.splashscreen)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.security.crypto)
  implementation(libs.coil.compose)
  implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.androidx.work.runtime.ktx)
  implementation("com.google.code.gson:gson:2.13.2")
  implementation("com.google.ai.edge.litertlm:litertlm-android:0.13.1")
  implementation(libs.mlkit.text.recognition.korean)
  implementation(libs.lottie.compose)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  implementation(libs.retrofit)
  implementation("com.jakewharton.retrofit:retrofit2-kotlinx-serialization-converter:1.0.0")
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
