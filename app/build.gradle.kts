import java.net.URI
import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Release signing. Copy keystore.properties.example to keystore.properties (it is git-ignored)
// and fill it in; until then release builds are signed with the debug key so they still install.
val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply { if (keystoreFile.exists()) keystoreFile.inputStream().use { load(it) } }

// Speech recognition for captions: sherpa-onnx (Apache 2.0), which runs open speech models on
// the phone. It is not published to Maven Central, and at 58 MB it does not belong in the
// repository, so the first build fetches it from the project's GitHub release and checks it
// against a known checksum. Later builds find it in app/libs and fetch nothing.
val speechLibraryVersion = "2.0.4"
val speechLibrarySha256 = "1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc"
val speechLibrary = layout.projectDirectory.file("libs/sherpa-onnx-$speechLibraryVersion.aar").asFile

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

val fetchSpeechLibrary by tasks.registering {
    description = "Downloads the sherpa-onnx Android library into app/libs if it is not there."
    outputs.file(speechLibrary)
    onlyIf { !speechLibrary.exists() || sha256(speechLibrary) != speechLibrarySha256 }
    doLast {
        val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$speechLibraryVersion/${speechLibrary.name}"
        logger.lifecycle("Fetching $url")
        speechLibrary.parentFile.mkdirs()
        val part = File(speechLibrary.path + ".part")
        URI(url).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it, 1 shl 16) } }
        val actual = sha256(part)
        if (actual != speechLibrarySha256) {
            part.delete()
            error("${speechLibrary.name} does not match its checksum (got $actual). Not using it.")
        }
        part.renameTo(speechLibrary)
    }
}
tasks.named("preBuild") { dependsOn(fetchSpeechLibrary) }

android {
    namespace = "com.cuts.editor"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.cuts.editor"
        minSdk = 29
        targetSdk = 36
        versionCode = 6
        versionName = "0.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Optional. Register the app at developers.facebook.com and put the id in
        // ~/.gradle/gradle.properties as CUTS_META_APP_ID to share straight into the Reels
        // composer. Without it, sharing goes through Instagram's normal share screen.
        buildConfigField("String", "META_APP_ID", "\"${providers.gradleProperty("CUTS_META_APP_ID").orNull ?: ""}\"")
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Your own key when keystore.properties exists; otherwise the debug key, so
            // `./gradlew installRelease` works out of the box. Never publish a debug-signed build.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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

    // The speech library is native code, built once per kind of processor. One APK per kind
    // keeps each download small; the universal one carries them all for when you don't know.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    packaging {
        jniLibs {
            // Only the Kotlin bindings and the runtime they call are used.
            excludes += setOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so", "lib/x86/**")
            // Compressed inside the APK: about half the download, at the cost of Android
            // unpacking them at install.
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    // Installs the baseline profile (src/main/baseline-prof.txt) when the app isn't from a store.
    implementation(libs.androidx.profileinstaller)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.media3.common)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.effect)
    implementation(libs.media3.transformer)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(files(speechLibrary))

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
}
