plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.grwallpaper.packs"
    compileSdk = 37
    defaultConfig.minSdk = 31
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    api(libs.serialization.json)
    testImplementation(libs.junit)
}
