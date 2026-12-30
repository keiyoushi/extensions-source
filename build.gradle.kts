buildscript {
    dependencies {
        classpath(libs.kotlin.gradle)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.serialization) apply false

    alias(kei.plugins.spotless)
    alias(kei.plugins.docs)
}

// lib:cronetruntime is an APK, not a library
val libraries = project(":lib").subprojects.filter { it.name != "cronetruntime" }
dependencies {
    dokka(project(":core"))
    libraries.forEach { dokka(it) }
}

val buildLogic: IncludedBuild = gradle.includedBuild("build-logic")
tasks {
    listOf("clean", "spotlessApply", "spotlessCheck").forEach { task ->
        named(task) {
            dependsOn(buildLogic.task(":$task"))
        }
    }
}
