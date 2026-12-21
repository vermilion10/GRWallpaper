plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.grwallpaper.wallpaper"
    compileSdk = 37
    defaultConfig.minSdk = 31
}

dependencies {
    implementation(project(":render"))
    implementation(project(":packs"))
    api(libs.androidx.datastore.preferences)
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
}
