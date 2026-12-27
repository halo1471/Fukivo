import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.fukivo.app"
    compileSdk = 35
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.fukivo.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    /**
     * Sabit debug imzasi. Makine/format degisse de ayni anahtar kullanilir; boylece
     * kurulu uygulamanin uzerine guncelleme kurulabilir. Bu bir *debug* anahtaridir,
     * release imzasi degildir ve sir olarak kabul edilmez.
     */
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("keystore/fukivo-debug.jks")
            storePassword = "android"
            keyAlias = "fukivo-debug"
            keyPassword = "android"
            // LDPlayer/eski Android surumlerinde kurulum icin v1 gerekir; v2/v3 de acik.
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        create("release") {
            val propertiesFile = rootProject.file("keystore/release.properties")
            if (propertiesFile.isFile) {
                val properties = Properties().apply {
                    propertiesFile.inputStream().use { load(it) }
                }
                storeFile = rootProject.file(properties.getProperty("storeFile"))
                storePassword = properties.getProperty("storePassword")
                keyAlias = properties.getProperty("keyAlias")
                keyPassword = properties.getProperty("keyPassword")
            } else {
                logger.warn("keystore/release.properties missing; release falls back to debug signing key")
                storeFile = rootProject.file("keystore/fukivo-debug.jks")
                storePassword = "android"
                keyAlias = "fukivo-debug"
                keyPassword = "android"
            }
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        // Uygulama genelinde uzanti paketlerini taramak icin tasarlanmistir.
        disable.add("QueryAllPackagesPermission")
    }

    testOptions {
        // Robolectric tabanli Room migration testi kaynaklara erisir.
        unitTests.isIncludeAndroidResources = true
    }

    sourceSets {
        // Room sema JSON'lari Robolectric migration testinde okunur. Yalnizca
        // debug varyantina eklenir; release APK'ya girmez.
        getByName("debug").assets.srcDir(layout.projectDirectory.dir("schemas"))
    }

    packaging {
        // Native kutuphaneleri APK icinde sikistirir; kurulumda cikarilir.
        // Bu, APK boyutunu ~150 MB bandina indirir ve LDPlayer kurulumunu duzeltir.
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // okhttp-jvm ve okhttp-brotli ayni OSGi manifest'ini tasiyor; cakismayi kaldir.
            excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        }
    }
}

ksp {
    // Room sema JSON'leri migration testleri ve surum gecmisi icin saklanir.
    arg("room.schemaLocation", layout.projectDirectory.dir("schemas").asFile.absolutePath)
}

configurations.configureEach {
    // OkHttp 5'in Android varyanti compileSdk 37 ve Kotlin 2.2 stdlib istiyor.
    // JVM varyantini kullaniyoruz; Coil'in getirdigi KMP okhttp modulunu disliyoruz.
    exclude(group = "com.squareup.okhttp3", module = "okhttp")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)

    implementation(project(":source-api"))
    implementation(project(":core-common"))
    implementation(platform(libs.kotlinx.coroutines.bom))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.protobuf)
    implementation(libs.androidx.preference)
    implementation(libs.rxjava)
    implementation(libs.jsoup)

    implementation(libs.coil.compose)
    implementation(libs.okhttp)
    // Mihon eklentileri OkHttp istemcilerini okhttp3.brotli/zstd/dnsOverHttps/logging ile kurar;
    // host bu siniflari saglamali (Mihon'un "okhttp" bundle'i ile ayni set).
    implementation(libs.okhttp.brotli)
    implementation(libs.okhttp.zstd)
    implementation(libs.okhttp.dnsoverhttps)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.onnxruntime.android)

    implementation(libs.mlkit.text.recognition)
    implementation(libs.mlkit.text.recognition.chinese)
    implementation(libs.mlkit.text.recognition.japanese)
    implementation(libs.mlkit.text.recognition.korean)
    implementation(libs.mlkit.translate)

    implementation(libs.opencv)

    testImplementation(libs.junit)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
