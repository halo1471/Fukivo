plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}

// OkHttp 5 ve bazi kutuphaneler stdlib 2.2.x istiyor; Kotlin 2.0.21 derleyicisi
// 2.2 metadata'sini okuyamadigi icin stdlib 2.1.21'e sabitliyoruz.
allprojects {
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin" && requested.name.startsWith("kotlin-stdlib")) {
                useVersion("2.1.21")
            }
        }
    }
}
