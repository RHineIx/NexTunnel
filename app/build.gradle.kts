plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.nextunnel"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "app.nextunnel"
        minSdk = 24
        targetSdk = 36
        // The release workflow overrides these from the git tag
        // (-PappVersionName / -PappVersionCode); defaults are for local builds.
        versionCode = (project.findProperty("appVersionCode") as String?)?.toInt() ?: 10914
        versionName = (project.findProperty("appVersionName") as String?) ?: "1.9.14"

        // Engines ship only as arm64-v8a PIE executables.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        // Real release key, supplied via environment (local secrets dir or
        // CI secrets). Never commit the keystore or passwords: this repo
        // is public. Falls back to the debug key when unset.
        create("release") {
            val ksPath = System.getenv("KEYSTORE_PATH")
            // Partial signing config is always a mistake (e.g. a missing
            // CI secret): fail loudly instead of signing with empty
            // credentials. Fully unset still falls back to debug for
            // local test builds; CI fails earlier on missing secrets.
            val signingEnv = listOf(
                "KEYSTORE_PATH", "KEYSTORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD",
            )
            val present = signingEnv.filter { !System.getenv(it).isNullOrBlank() }
            if (present.isNotEmpty() && present.size < signingEnv.size) {
                throw GradleException(
                    "Incomplete release signing config, missing: " +
                        (signingEnv - present.toSet()).joinToString(", "),
                )
            }
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (System.getenv("KEYSTORE_PATH").isNullOrBlank()) {
                signingConfigs.getByName("debug")
            } else {
                signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling.preview)
    implementation("com.google.zxing:core:3.5.3")
    implementation(libs.haze)
    testImplementation("junit:junit:4.13.2")
}
