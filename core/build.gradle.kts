plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)

    alias(kei.plugins.android.base)
    alias(kei.plugins.spotless)
    alias(kei.plugins.docs)
}

android {
    namespace = "keiyoushi.core"

    buildFeatures {
        resValues = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    compileOnly(libs.bundles.common)
    compileOnly(project(":stub"))

    testImplementation(libs.bundles.common)
    testImplementation(project(":stub"))
    testImplementation(libs.androidx.webkit)
    testImplementation(libs.junit)
}
