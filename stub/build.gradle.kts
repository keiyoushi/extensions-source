plugins {
    alias(libs.plugins.android.library)

    alias(kei.plugins.android.base)
    alias(kei.plugins.spotless)
}

android {
    namespace = "eu.kanade.tachiyomi.extensions"
}

dependencies {
    compileOnly(libs.okhttp.core)
    compileOnly(libs.kotlin.json)
}
