plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    id("com.google.devtools.ksp")

    alias(kei.plugins.android.base)
    alias(kei.plugins.spotless)
}

android {
    namespace = "keiyoushi.core"

    buildFeatures {
        resValues = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // assets/strings.json: read at build time by the KSP processor, at runtime by describe
    sourceSets["main"].assets.directories.add("assets")
    sourceSets["test"].resources.directories.add("assets")
}

dependencies {
    compileOnly(libs.bundles.common)
    compileOnly(project(":stub"))
    ksp(project(":compiler"))

    testImplementation(libs.bundles.common)
    testImplementation(project(":stub"))
    testImplementation(libs.androidx.webkit)
    testImplementation(libs.junit)
}

// Core's models (keiyoushi.source.model), their conversions to the app's and the preview interface copies are
// generated from the stub (compiler/.../ModelProcessor.kt, CONTRIBUTING.md "Preview API")
ksp {
    arg("kei_models", "true")
}
