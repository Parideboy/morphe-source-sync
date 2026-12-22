plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "dev.parideboy.morphesync"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.parideboy.morphesync"
        minSdk = 29
        targetSdk = 36
        versionCode = 10
        versionName = "3.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // Run :app:lintRelease by hand; it reports the deliberate QUERY_ALL_PACKAGES as an error.
    lint {
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.material)
    testImplementation(libs.json) // android.jar only stubs org.json
    testImplementation(libs.junit)
}
