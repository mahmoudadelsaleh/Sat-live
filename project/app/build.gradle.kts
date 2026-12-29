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
        versionCode = 201
        versionName = "1.5.1"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release { isMinifyEnabled = false }
        // نسخة خفيفة للتحميل اليدوي: معمارية واحدة، تصغير كود وموارد، وتوقيع مفتاح الديبج
        // عشان تتثبت فوق نسخة 1.5.x من غير إزالة.
        create("slim") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            isDebuggable = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging {
        // ضغط المكتبات الأصلية جوه الـAPK: libvlc لوحده 43 ميجا غير مضغوط، وبيتضغط لحوالي 19 ميجا.
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*"
            )
        }
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.78.1")
    implementation("com.google.android.material:material:1.12.0")
    // لو فشل تحميل هذا الإصدار جرّب 3.5.1
    implementation("org.videolan.android:libvlc-all:3.6.0")
}

androidComponents {
    onVariants(selector().withBuildType("slim")) { variant ->
        variant.ndk?.abiFilters?.add("arm64-v8a")
    }
}
