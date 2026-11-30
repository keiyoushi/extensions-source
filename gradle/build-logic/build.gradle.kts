plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.samWithReceiver)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.spotless)
    `java-gradle-plugin`
}

// Configuration should be synced with [/gradle/build-logic/src/main/kotlin/PluginSpotless.kt]
val ktlintVersion = libs.ktlint.bom.get().version
val editorConfigFile = rootProject.file("../../.editorconfig")
spotless {
    kotlin {
        target("src/**/*.kt", "*.kts")
        ktlint(ktlintVersion)
            .setEditorConfigPath(editorConfigFile)
            .editorConfigOverride(
                mapOf(
                    "max_line_length" to 2147483647,
                ),
            )
        trimTrailingWhitespace()
        endWithNewline()
    }
}

dependencies {
    compileOnly(gradleKotlinDsl())
    compileOnly(libs.android.gradle)
    compileOnly(libs.kotlin.gradle)
    implementation(libs.apksig)
    implementation(libs.asm.commons)
    implementation(libs.kotlin.metadata)
    implementation(libs.kotlinpoet)
    implementation(libs.ksp.gradle)
    implementation(libs.kotlin.json)
    implementation(libs.spotless.gradle)
    implementation(libs.tapmoc.gradle)

    // These allow us to reference the dependency catalog inside our compiled plugins
    compileOnly(files(libs::class.java.superclass.protectionDomain.codeSource.location))
    compileOnly(files(kei::class.java.superclass.protectionDomain.codeSource.location))
}

// Preview API tests: a fake app (previewStub: the lib and an app that has its preview members; previewStock: one that
// doesn't), core (its preview dir plus the sources generated from previewStub) and fake extensions shaped like KSP's
// output, compiled here and loaded by PreviewPassTest.
val previewStub = sourceSets.create("previewStub")
val previewStock = sourceSets.create("previewStock")
val previewBadLib = sourceSets.create("previewBadLib")
val previewCore = sourceSets.create("previewCore")
val previewExtensions = listOf("previewExt", "previewExtSingle", "previewExtPlain", "previewExtSinglePlain", "previewBad").map { sourceSets.create(it) }

val generatePreviewCore = tasks.register<JavaExec>("generatePreviewCore") {
    val out = layout.buildDirectory.dir("generated/previewCore")
    val stub = previewStub.output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("io.github.keiyoushi.gradle.preview.GenerateFixtureCoreKt")
    inputs.files(stub)
    outputs.dir(out)
    argumentProviders += CommandLineArgumentProvider { listOf(out.get().asFile.path) + stub.map { it.path } }
}
kotlin.sourceSets.getByName("previewCore").kotlin.srcDirs("../../core/src/main/kotlin/keiyoushi/preview", generatePreviewCore)

dependencies {
    for (set in listOf(previewStub, previewStock, previewBadLib, previewCore) + previewExtensions) {
        add(set.implementationConfigurationName, kotlin("stdlib"))
    }
    for (set in listOf(previewBadLib, previewCore) + previewExtensions) add(set.compileOnlyConfigurationName, previewStub.output)
    for (set in previewExtensions) add(set.compileOnlyConfigurationName, previewCore.output)
    testImplementation(libs.junit)
}

tasks.test {
    for (set in listOf(previewStub, previewStock, previewBadLib, previewCore) + previewExtensions) {
        inputs.files(set.output).withPropertyName(set.name)
        systemProperty(set.name, set.output.classesDirs.asPath)
    }
}

samWithReceiver {
    annotation("org.gradle.api.HasImplicitReceiver")
}

gradlePlugin {
    plugins {
        register("android-base") {
            id = kei.plugins.android.base.get().pluginId
            implementationClass = "AndroidBasePlugin"
        }
        register("extension") {
            id = kei.plugins.extension.get().pluginId
            implementationClass = "ExtensionPlugin"
        }
        register("library") {
            id = kei.plugins.library.get().pluginId
            implementationClass = "LibraryPlugin"
        }
        register("spotless") {
            id = kei.plugins.spotless.get().pluginId
            implementationClass = "SpotlessPlugin"
        }
        register("theme") {
            id = kei.plugins.multisrc.get().pluginId
            implementationClass = "ThemePlugin"
        }
    }
}
