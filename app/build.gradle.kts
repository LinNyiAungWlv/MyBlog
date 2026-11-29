import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// LinkedIn keys are kept in local.properties, which is not committed to Git,
// so the client secret never ends up in the public repository.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

android {
    namespace = "wlv.ac.uk.myblog"
    compileSdk = 36

    defaultConfig {
        applicationId = "wlv.ac.uk.myblog"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Makes the keys available in Java as BuildConfig.LINKEDIN_CLIENT_ID / _SECRET
        buildConfigField("String", "LINKEDIN_CLIENT_ID",
            "\"${localProperties.getProperty("LINKEDIN_CLIENT_ID", "")}\"")
        buildConfigField("String", "LINKEDIN_CLIENT_SECRET",
            "\"${localProperties.getProperty("LINKEDIN_CLIENT_SECRET", "")}\"")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {

    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.activity)
    implementation(libs.constraintlayout)
    testImplementation(libs.junit)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
}