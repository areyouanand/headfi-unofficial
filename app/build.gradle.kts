plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Version can be overridden from CI: -PAPP_VERSION_NAME=1.2.3 -PAPP_VERSION_CODE=42
val appVersionName = (project.findProperty("APP_VERSION_NAME") as String?) ?: "1.0.0"
val appVersionCode = (project.findProperty("APP_VERSION_CODE") as String?)?.toInt() ?: 1

android {
    namespace = "org.headfi.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.headfi.app"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            // Keystore is committed intentionally: this is an unofficial,
            // personal-convenience project. A stable key keeps installed
            // releases updatable in place. Not a Play publishing secret.
            storeFile = rootProject.file("keystore/headfi-release.keystore")
            storePassword = "headfi-unofficial-2026"
            keyAlias = "headfi"
            keyPassword = "headfi-unofficial-2026"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        // JVM parser tests never touch Android APIs; this keeps a stray Log call
        // in an error path from failing the run with "not mocked".
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material3.adaptive.navigation.suite)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.kotlinx.coroutines.android)

    // Native content layer (see net/): HTML is fetched with OkHttp using the
    // WebView's own cookies, then parsed into plain data classes with Jsoup.
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.coil.compose)

    debugImplementation(libs.androidx.ui.tooling)

    // JVM-only tests for the XenForo parsers, which take raw HTML strings.
    testImplementation(libs.junit)
    // Exercise the Android JSON response parser in JVM submission tests.
    testImplementation("org.json:json:20180813")
}
