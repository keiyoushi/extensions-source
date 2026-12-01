plugins {
    alias(libs.plugins.android.library)

    alias(kei.plugins.android.base)
    alias(kei.plugins.spotless)
}

android {
    namespace = "eu.kanade.tachiyomi.extensions"

    buildFeatures {
        resValues = false
    }
}

dependencies {
    compileOnly(libs.bundles.common)
}
