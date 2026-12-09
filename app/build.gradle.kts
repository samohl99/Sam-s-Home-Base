import java.io.StringReader
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/*
 * The key every build is signed with, debug and release alike. Android installs an update only
 * when it's signed with the same key as the app already on the phone, and Home Base keeps no
 * backup (restored widget ids would point nowhere), so a build signed with another key could only
 * go on after an uninstall that wipes the whole home screen. The owner's key lives outside the
 * repo; the gitignored local.properties says where (see README, "Keep your signing key"):
 *
 *   homebase.signing.storeFile=/full/path/to/homebase.keystore
 *   homebase.signing.storePassword=...
 *   homebase.signing.keyAlias=...
 *   homebase.signing.keyPassword=...
 *
 * Without them (a fresh clone) builds are signed with this computer's own debug key, as before.
 */
val localProperties = Properties().apply {
    providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.orNull
        ?.let { load(StringReader(it)) }
}
val signingKey: Map<String, String> = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
    .associateWith { localProperties.getProperty("homebase.signing.$it")?.trim().orEmpty() }

android {
    namespace = "com.homebase.launcher"
    // Compile-time only (Compose 1.13 needs 37.1+); runtime behaviour follows targetSdk.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.homebase.launcher"
        minSdk = 31
        targetSdk = 36
        // Stage 1 ring, stage 2 One UI parts, stage 3 widgets and settings, then drag and drop.
        versionCode = 4
        versionName = "0.4"
    }

    signingConfigs {
        // Set only part of the way, or pointing at a missing file, it stops the build: signing
        // with another key instead would make the next install fail on the phone.
        if (signingKey.values.any { it.isNotEmpty() }) {
            val missing = signingKey.filterValues { it.isEmpty() }.keys
            check(missing.isEmpty()) {
                "local.properties: set ${missing.joinToString { "homebase.signing.$it" }} as well, or remove every homebase.signing entry"
            }
            val store = rootProject.file(signingKey.getValue("storeFile"))
            // This repository is public: a key inside it is one `git add .` away from being published.
            check(!store.canonicalFile.startsWith(rootProject.projectDir.canonicalFile)) {
                "local.properties: homebase.signing.storeFile is inside the project; keep the signing key outside this public repository"
            }
            check(store.isFile) { "local.properties: homebase.signing.storeFile points at $store, which isn't there" }
            create("homeBase") {
                storeFile = store
                storePassword = signingKey.getValue("storePassword")
                keyAlias = signingKey.getValue("keyAlias")
                keyPassword = signingKey.getValue("keyPassword")
            }
        }
    }
    // The owner's key when local.properties names it, else this computer's debug key.
    val homeBaseSigning = signingConfigs.findByName("homeBase") ?: signingConfigs.getByName("debug")

    buildTypes {
        debug {
            signingConfig = homeBaseSigning
        }
        release {
            // The phone's daily build: optimised and shrunk with R8 (not debuggable, so ART can
            // precompile it), and signed with the same key as the debug build so Android Studio
            // can install either over the other without losing the home screen layout.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = homeBaseSigning
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
