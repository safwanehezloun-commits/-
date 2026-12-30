import java.util.Properties

plugins { id("com.android.application") }

val envProps = Properties().apply {
    val f = rootProject.file(".env")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun envStr(key: String): String =
    (System.getenv(key) ?: envProps.getProperty(key) ?: "")
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")

android {
    buildFeatures { buildConfig = true }
    namespace = "app.phonedive"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.phonedive"
        minSdk = 30
        targetSdk = 36
        versionCode = 10
        versionName = "1.0.8"
        buildConfigField("String", "SEED_GEMINI_KEY", "\"${envStr("SEED_GEMINI_KEY")}\"")
        buildConfigField("String", "SEED_DEEPSEEK_KEY", "\"${envStr("SEED_DEEPSEEK_KEY")}\"")
    }
    // People download the APK directly, so compress the libraries and the code inside it.
    packaging {
        jniLibs.useLegacyPackaging = true
        dex.useLegacyPackaging = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    val releaseStorePath = System.getenv("SIGNING_KEYSTORE_PATH")?.takeIf { it.isNotBlank() && file(it).exists() }
    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseStorePath != null) {
            create("release") {
                storeFile = file(releaseStorePath)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD") ?: ""
                keyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: ""
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD") ?: ""
            }
        }
    }
    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
        release {
            // Phones only. The x86 libraries are for emulators and added more than 110 MB.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            // Never package developer credentials in a distributable build.
            buildConfigField("String", "SEED_GEMINI_KEY", "\"\"")
            buildConfigField("String", "SEED_DEEPSEEK_KEY", "\"\"")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debugConfig")
        }
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.browser:browser:1.10.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    implementation("io.getstream:stream-webrtc-android:1.3.10")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
