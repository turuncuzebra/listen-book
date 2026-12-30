import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun configured(key: String, env: String, fallback: String): String =
    System.getenv(env)?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty(key)?.takeIf { it.isNotBlank() }
        ?: fallback

// Google'ın resmî test kimlikleri. Gerçek AdMob kimlikleri local.properties
// (admob.appId, admob.banner, admob.interstitial, admob.rewarded) veya
// LISTENBOOK_ADMOB_* ortam değişkenleriyle verilir.
val admobAppId = configured("admob.appId", "LISTENBOOK_ADMOB_APP_ID", "ca-app-pub-3940256099942544~3347511713")
val admobBannerId = configured("admob.banner", "LISTENBOOK_ADMOB_BANNER", "ca-app-pub-3940256099942544/6300978111")
val admobInterstitialId = configured("admob.interstitial", "LISTENBOOK_ADMOB_INTERSTITIAL", "ca-app-pub-3940256099942544/1033173712")
val admobRewardedId = configured("admob.rewarded", "LISTENBOOK_ADMOB_REWARDED", "ca-app-pub-3940256099942544/5224354917")

// Gemini API anahtarı depoya yazılmaz: local.properties (gemini.apiKey) veya LISTENBOOK_GEMINI_KEY.
val geminiKey = configured("gemini.apiKey", "LISTENBOOK_GEMINI_KEY", "")

android {
    namespace = "com.umay.pdfreader"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.umay.listenbook"
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "1.5-kitapdinle"
        manifestPlaceholders["admobAppId"] = admobAppId
        buildConfigField("String", "ADMOB_BANNER_ID", "\"$admobBannerId\"")
        buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"$admobInterstitialId\"")
        buildConfigField("String", "ADMOB_REWARDED_ID", "\"$admobRewardedId\"")
        buildConfigField("String", "GEMINI_KEY", "\"$geminiKey\"")
    }

    signingConfigs {
        create("release") {
            val props = Properties()
            val f = file("keystore.properties")
            if (f.exists()) f.inputStream().use { props.load(it) }
            storeFile = file(
                System.getenv("UMAY_STORE_FILE")
                    ?: props.getProperty("storeFile")
                    ?: "GUNCELLEME_ANAHTARLARI/umay-release.jks"
            )
            storePassword = System.getenv("UMAY_STORE_PASS") ?: props.getProperty("storePassword")
            keyAlias = System.getenv("UMAY_KEY_ALIAS") ?: props.getProperty("keyAlias") ?: "umay"
            keyPassword = System.getenv("UMAY_KEY_PASS") ?: props.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val rel = signingConfigs.getByName("release")
            val missing = rel.storeFile?.exists() != true || rel.storePassword.isNullOrEmpty()
            signingConfig = if (missing) signingConfigs.getByName("debug") else rel
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.media:media:1.7.0")
    implementation("com.google.android.gms:play-services-ads:24.9.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
