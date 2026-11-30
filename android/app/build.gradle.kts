plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Releases pass netmon's version (-PnetmonVersion=1.2.3); other builds are "dev",
// as netmon's own are.
val netmonVersion: String = providers.gradleProperty("netmonVersion").getOrElse("dev")

/** 1.2.3 is 10203: every release gets a larger code than the one before. */
fun versionCodeOf(version: String): Int {
    val parts = Regex("""^(\d+)\.(\d+)\.(\d+)$""").find(version)?.destructured ?: return 1
    val (major, minor, patch) = parts
    return major.toInt() * 10_000 + minor.toInt() * 100 + patch.toInt()
}

// Release builds are signed with the key these name, when they are set (as in CI
// for version tags); without them, release APKs are unsigned.
val keystore: String? = providers.environmentVariable("NETMON_ANDROID_KEYSTORE").orNull

android {
    namespace = "io.github.duxet.netmon"
    compileSdk = 37

    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storePassword = providers.environmentVariable("NETMON_ANDROID_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("NETMON_ANDROID_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("NETMON_ANDROID_KEY_PASSWORD").orNull ?: storePassword
            }
        }
    }

    defaultConfig {
        applicationId = "io.github.duxet.netmon"
        minSdk = 26
        // Apps that target 37 need the ACCESS_LOCAL_NETWORK runtime permission to
        // reach the local network, which is where netmon usually is: asking for it
        // comes with moving to 37.
        targetSdk = 36
        versionCode = versionCodeOf(netmonVersion)
        versionName = netmonVersion
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        // The app follows netmon's releases, not the newest libraries; for the
        // target SDK, see targetSdk above.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
        abortOnError = true
        warningsAsErrors = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.navigation.suite)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
