plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mas.satlive"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.mas.satlive.v2"
        minSdk = 26
        targetSdk = 34
        versionCode = 301
        versionName = "1.4.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // مسارين: نسخة ثابتة هي اللي بيستخدمها، ونسخة تجريبية بتتثبت جنبها
    // بنفس الكود بالظبط، الفرق الوحيد الباكدج والاسم الظاهر.
    flavorDimensions += "track"
    productFlavors {
        create("stable") {
            dimension = "track"
            resValue("string", "app_name", "سات لايف 2")
        }
        create("trial") {
            dimension = "track"
            applicationIdSuffix = ".trial"
            resValue("string", "app_name", "سات لايف 2 تجريبي")
        }
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }
    // BouncyCastle بيجي بثلاث نسخ من نفس الملف، وده بيوقف الدمج
    packaging {
        resources {
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.78.1")
    implementation("com.google.android.material:material:1.12.0")
    // لو فشل تحميل هذا الإصدار جرّب 3.5.1
    implementation("org.videolan.android:libvlc-all:3.6.0")
}
