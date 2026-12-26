import java.time.Duration
import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.studynexus.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.studynexus.mobile"
        minSdk = 26
        targetSdk = 35
        val appVersionCode = System.getenv("APP_VERSION_CODE")?.toIntOrNull() ?: 1
        val appVersionName = System.getenv("APP_VERSION_NAME")
            ?.trim()
            ?.removePrefix("v")
            ?.takeIf { it.isNotBlank() }
            ?: "0.1.0-beta.3"
        versionCode = appVersionCode
        versionName = appVersionName
        manifestPlaceholders["oauthScheme"] = "com.studynexus.mobile"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val gdriveClientId = System.getenv("GDRIVE_CLIENT_ID")
            ?: System.getenv("EXPO_PUBLIC_GDRIVE_CLIENT_ID")
            ?: ""
        buildConfigField("String", "GDRIVE_CLIENT_ID", "\"$gdriveClientId\"")
    }

    signingConfigs {
        create("release") {
            val storePath = System.getenv("ANDROID_KEYSTORE_PATH")
            if (!storePath.isNullOrBlank() && File(storePath).exists()) {
                storeFile = File(storePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // Installs next to the released app, with data of its own.
            applicationIdSuffix = ".debug"
            // Google returns the sign-in to the released app's address, so Drive is off here.
            buildConfigField("String", "GDRIVE_CLIENT_ID", "\"\"")
            manifestPlaceholders["oauthScheme"] = "com.studynexus.mobile.debug"
        }
        release {
            ndk {
                abiFilters += listOf("arm64-v8a")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            val releaseConfig = signingConfigs.getByName("release")
            if (releaseConfig.storeFile != null) {
                signingConfig = releaseConfig
            }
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

    // These tests run both on the build machine and on virtual phones.
    sourceSets {
        getByName("test").java.srcDir("src/sharedTest/java")
        getByName("androidTest").java.srcDir("src/sharedTest/java")
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.junit4)
    testRuntimeOnly(libs.junit.vintage.engine)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.test.runner)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // The suite takes about a minute. A stuck test should fail, not hang the build.
    timeout.set(Duration.ofMinutes(8))
    // Optional pictures of the screens, drawn without a phone. See ScreensTest.
    (project.findProperty("pictures") as String?)?.let {
        systemProperty("studynexus.pictures", it)
        systemProperty("robolectric.graphicsMode", "NATIVE")
    }
}
