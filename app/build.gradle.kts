plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// R8 (تصغير الكود والموارد) مفعّل دائماً. لعزل مشكلة يُشتبه أنها من التصغير يكفي ضبط
// OBD_NO_MINIFY=1 كمتغير بيئة عند البناء، دون تعديل أي ملف.
val minify = System.getenv("OBD_NO_MINIFY") != "1"

android {
    namespace = "com.obddoctor"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.obddoctor"
        minSdk = 26
        targetSdk = 34
        versionCode = System.getenv("APP_VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("APP_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "1.0.0"
    }

    // التوقيع: إذا وُجد keystore في المتغيرات (من أسرار GitHub) نستخدمه، وإلا نوقّع بمفتاح debug
    // كي يبقى الـ APK قابلاً للتثبيت دائماً.
    val ksPath = System.getenv("KEYSTORE_PATH")
    signingConfigs {
        if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }
    // نسخة APK منفصلة لكل معمارية معالج + نسخة universal تعمل على الجميع
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildTypes {
        release {
            isMinifyEnabled = minify
            isShrinkResources = minify
            isDebuggable = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    // فحص lint لا يوقف بناء الإصدار
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // اختبارات JVM صرفة (بدون أندرويد): Elm327 وDtcDb وVinDecoder والتخزين
    testImplementation("junit:junit:4.13.2")
    // org.json حقيقي على مسار الاختبار (نسخة أندرويد المموّهة لا تعمل في اختبارات JVM)
    testImplementation("org.json:json:20240303")
}
