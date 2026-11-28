// AGP 9 compiles Kotlin itself (built-in Kotlin), so no separate Kotlin plugin is applied.
// The Kotlin JVM target follows compileOptions.targetCompatibility below.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.supernova.meydan"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.supernova.meydan"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        vectorDrawables.useSupportLibrary = true

        // Default server address. Emulator: 10.0.2.2 is the laptop running XAMPP.
        // On a real phone, change it in the app: long-press the "Log in" button on the
        // Log in screen and enter http://<laptop IPv4>/meydan_api/
        buildConfigField("String", "BASE_URL", "\"http://10.0.2.2/meydan_api/\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.viewpager2)

    // Backend phase
    implementation(libs.volley)                 // Web API calls (PHP + MySQL server)
    implementation(libs.glide)                  // Loading ground photos from the server
    implementation(libs.androidx.work)          // Background sync when internet comes back
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)     // Push notifications
}
