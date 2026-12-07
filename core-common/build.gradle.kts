plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "eu.kanade.tachiyomi.core.common"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-proguard.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    api(platform(libs.kotlinx.coroutines.bom))
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    api(libs.kotlinx.serialization.json.okio)
    // Mihon'un core/common modulu ile ayni ag API'si: eklentiler bu siniflarin
    // host surecinde cozulebilmesini bekler.
    api(libs.okhttp)
    api(libs.okhttp.logging)
    api(libs.okhttp.brotli)
    api(libs.okhttp.zstd)
    api(libs.okhttp.dnsoverhttps)
    api(libs.okio)
    api(libs.injekt)
    api(libs.rxjava)
    api(libs.jsoup)

    implementation(libs.quickjs)

    testImplementation(libs.junit)
}
