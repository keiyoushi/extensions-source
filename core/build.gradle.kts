import io.github.keiyoushi.gradle.tasks.GeneratePreviewApiTask

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)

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
}

dependencies {
    compileOnly(libs.bundles.common)
    compileOnly(libs.tachiyomi.lib.v16)

    testImplementation(libs.bundles.common)
    testImplementation(libs.tachiyomi.lib.v16)
    testImplementation(libs.androidx.webkit)
    testImplementation(libs.junit)
}

// Preview API (CONTRIBUTING.md): shims, relocated types and converters generated from the @PreviewApi declarations
// on the compile classpath (extensions-lib), in keiyoushi.preview.gen.
androidComponents.onVariants { variant ->
    val generate = tasks.register<GeneratePreviewApiTask>("generate${variant.name.replaceFirstChar { it.uppercase() }}PreviewApi") {
        libraryClasspath.from(variant.compileClasspath)
        outputDir.set(layout.buildDirectory.dir("generated/source/previewApi/${variant.name}"))
    }
    variant.sources.kotlin?.addGeneratedSourceDirectory(generate, GeneratePreviewApiTask::outputDir)
}
