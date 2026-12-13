import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The release workflow passes the version from the git tag: -PappVersion=1.2.3 -PappVersionCode=10203
val appVersion = (project.findProperty("appVersion") as String?) ?: "0.1.0"
val appVersionCode = (project.findProperty("appVersionCode") as String?)?.toInt() ?: 1

android {
    namespace = "app.remotecontrolforpc"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.remotecontrolforpc"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion
    }

    // Updates only install over the installed app when signed with the same key every time, so releases use one fixed keystore.
    signingConfigs {
        // The key is committed on purpose so that CI needs no secrets and every release is signed with the same key.
        // Anyone could therefore sign an APK that looks like an update, but the app only downloads updates from this
        // repository's releases. To keep the key private instead, set the ANDROID_KEYSTORE_* variables (the workflow passes them).
        create("release") {
            fun env(name: String, fallback: String) = System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fallback   // CI passes empty strings for unset secrets
            storeFile = file(env("ANDROID_KEYSTORE_PATH", "release.jks"))
            storePassword = env("ANDROID_KEYSTORE_PASSWORD", "remotecontrolforpc")
            keyAlias = env("ANDROID_KEY_ALIAS", "release")
            keyPassword = env("ANDROID_KEY_PASSWORD", "remotecontrolforpc")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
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
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
