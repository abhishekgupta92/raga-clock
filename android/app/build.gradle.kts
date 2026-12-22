import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Anonymous usage counts go to Google Analytics for Firebase, set up by app/google-services.json (not a secret).
// Without the file the app still builds and sends nothing.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")

// The debug build has its own package name (.debug), which the Firebase project doesn't know: it sends nothing.
tasks.matching { it.name == "processDebugGoogleServices" }.configureEach { enabled = false }

// Release signing is read from keystore.properties, which is gitignored and
// never committed. Without it the release build is simply unsigned, so a
// missing keystore cannot silently produce an unsignable artifact.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val hasKeystore = keystorePropertiesFile.exists()
val keystoreProperties = Properties().apply {
    if (hasKeystore) keystorePropertiesFile.inputStream().use { load(it) }
}

android {
    namespace = "org.navgurukul.raga"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.navgurukul.raga"
        // 24 covers ~98% of active devices and is the floor for the
        // YouTube player's WebView requirements.
        minSdk = 24
        targetSdk = 36
        // CI passes -PversionCode=<one more than Play has seen> (see .github/workflows/play-internal.yml).
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 6
        versionName = "1.1.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        resourceConfigurations += listOf("en")
    }

    signingConfigs {
        if (hasKeystore) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasKeystore) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    lint {
        // lintVitalAnalyzeRelease crashes inside lint itself on this toolchain
        // ("Unexpected failure during lint analysis ... this is a bug in lint"),
        // which blocks assembleRelease. Lint still runs via the normal `lint`
        // task; this only stops the release build aborting on lint's own crash.
        checkReleaseBuilds = false
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Robolectric runs the app's screens as plain unit tests, with no emulator (LaunchSmokeTest).
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.okhttp)

    // Opens the donate page and external links in a Custom Tab rather than
    // punting the user into a bare browser.
    implementation(libs.androidx.browser)

    // The official YouTube IFrame player, wrapped for Android. Playback must
    // stay inside this view: see the policy note in player/.
    implementation(libs.youtube.player.core)

    // Openly licensed Internet Archive audio, and only that, plays through our
    // own player in a media session, which is what lets it carry on with the
    // screen off. YouTube never goes near this path.
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)

    // Anonymous usage counts (Analytics.kt), without the advertising ID library.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics) {
        exclude(group = "com.google.android.gms", module = "play-services-ads-identifier")
    }

    debugImplementation(libs.androidx.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.junit)
}
