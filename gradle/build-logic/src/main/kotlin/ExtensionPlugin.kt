import com.android.build.api.artifact.ScopedArtifact
import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.attributes.BuildTypeAttr
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.BuildConfigField
import com.android.build.api.variant.ScopedArtifacts
import com.android.build.gradle.tasks.PackageAndroidArtifact
import com.google.devtools.ksp.gradle.KspExtension
import io.github.keiyoushi.gradle.api.DeeplinkFilter
import io.github.keiyoushi.gradle.api.dsl.ExtensionDeeplink
import io.github.keiyoushi.gradle.api.dsl.KeiyoushiExtension
import io.github.keiyoushi.gradle.api.dsl.KeiyoushiThemeExtension
import io.github.keiyoushi.gradle.internal.ExtensionMetadata
import io.github.keiyoushi.gradle.internal.ResolvedSource
import io.github.keiyoushi.gradle.internal.SourceMetadata
import io.github.keiyoushi.gradle.internal.EXTENSION_LIB_VERSION
import io.github.keiyoushi.gradle.internal.configureRuntimeConsumer
import io.github.keiyoushi.gradle.internal.extensions.alias
import io.github.keiyoushi.gradle.internal.extensions.compileOnly
import io.github.keiyoushi.gradle.internal.extensions.implementation
import io.github.keiyoushi.gradle.internal.extensions.kei
import io.github.keiyoushi.gradle.internal.extensions.ksp
import io.github.keiyoushi.gradle.internal.extensions.libs
import io.github.keiyoushi.gradle.internal.extensions.lintChecks
import io.github.keiyoushi.gradle.internal.extensions.plugins
import io.github.keiyoushi.gradle.internal.extensions.testImplementation
import io.github.keiyoushi.gradle.internal.toMetadata
import io.github.keiyoushi.gradle.tasks.ComputeContentHashTask
import io.github.keiyoushi.gradle.tasks.CreateExtensionJarTask
import io.github.keiyoushi.gradle.tasks.GenerateManifestTask
import io.github.keiyoushi.gradle.tasks.GenerateSourceInfoTask
import io.github.keiyoushi.gradle.tasks.SignExtensionJarTask
import kotlinx.serialization.json.Json
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.attributes.Usage
import org.gradle.api.artifacts.type.ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.findByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.property
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType

@Suppress("UNUSED")
class ExtensionPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        plugins {
            alias(libs.plugins.android.application)
            alias(libs.plugins.kotlin.serialization)
            alias(libs.plugins.ksp)

            alias(kei.plugins.android.base)
            alias(kei.plugins.spotless)
        }

        val keiyoushi = extensions.create<KeiyoushiExtension>("keiyoushi")
        val dirSuffix = "${project.parent?.name}.${project.name}"
        val pkgName = keiyoushi.pkgName.orElse(dirSuffix)

        android {
            namespace = "eu.kanade.tachiyomi.extension"

            sourceSets {
                named("main") {
                    manifest.srcFile(rootProject.file("common/AndroidManifest.xml"))
                    java.directories.clear()
                    java.directories.add("src")
                    kotlin.directories.clear()
                    kotlin.directories.add("src")
                    res.directories.clear()
                    res.directories.add("res")
                    assets.directories.clear()
                    assets.directories.add("assets")
                }
                named("test") {
                    kotlin.directories.clear()
                    kotlin.directories.add("test")
                    resources.directories.clear()
                    resources.directories.add("test-resources")
                }
            }

            testOptions {
                unitTests.isReturnDefaultValues = true
            }

            lint {
                checkReleaseBuilds = false
            }

            signingConfigs {
                create("release") {
                    storeFile = rootProject.file("signingkey.jks")
                    storePassword = providers.environmentVariable("KEY_STORE_PASSWORD").orNull
                    keyAlias = providers.environmentVariable("ALIAS").orNull
                    keyPassword = providers.environmentVariable("KEY_PASSWORD").orNull
                }
            }

            buildTypes {
                named("release") {
                    signingConfig = if (rootProject.file("signingkey.jks").exists()) {
                        signingConfigs.getByName("release")
                    } else {
                        signingConfigs.getByName("debug")
                    }
                    isMinifyEnabled = true
                    proguardFiles(rootProject.file("common/proguard-rules.pro"))
                    @Suppress("UnstableApiUsage")
                    vcsInfo.include = false
                }
            }

            dependenciesInfo {
                includeInApk = false
            }

            buildFeatures {
                buildConfig = true
            }

            packaging {
                resources.excludes.add("kotlin-tooling-metadata.json")
            }
        }

        val themeExtension = keiyoushi.theme.map { themeName ->
            evaluationDependsOn(":lib-multisrc:$themeName").extensions.findByType<KeiyoushiThemeExtension>()
                ?: throw AssertionError("Theme project :lib-multisrc:$themeName must apply kei.plugins.multisrc")
        }

        val versionCodeProvider = themeExtension.flatMap { themeKeiyoushi ->
            themeKeiyoushi.baseVersionCode.zip(keiyoushi.versionCode) { base, ext -> base + ext }
        }.orElse(keiyoushi.versionCode)

        val versionNameProvider = versionCodeProvider.map { "$EXTENSION_LIB_VERSION.$it" }

        val libVersionCode = EXTENSION_LIB_VERSION.split(".").joinToString("") { it.padStart(2, '0') }.toInt()
        val androidVersionCodeProvider = versionCodeProvider.map { libVersionCode * 1000 + it }

        val codePackage = "eu.kanade.tachiyomi.extension.$dirSuffix"

        configureRuntimeConsumer(provider { codePackage })

        // Resolved here, as the app would resolve a relative name against the application ID, which pkgName can change
        val migratorClassProvider = keiyoushi.migratorClass.map { if (it.startsWith(".")) codePackage + it else it }

        val themeDeeplinks = themeExtension
            .flatMap { it.deeplinks }
            .orElse(emptyList())

        val defaultHostsProvider = keiyoushi.sources.map { sources ->
            sources.flatMap { it.resolvedBaseUrl.get().allUrls() }.mapNotNull(::extractHost)
        }

        val deeplinksProvider = keiyoushi.deeplinks
            .zip(themeDeeplinks) { local, theme -> local + theme }
            .zip(defaultHostsProvider) { specs, defaultHosts ->
                specsToFilters(specs, defaultHosts)
            }

        val manifestTask = tasks.register<GenerateManifestTask>("generateExtensionManifest") {
            this.filters.set(deeplinksProvider)
            this.extensionName.set(keiyoushi.name)
            this.contentWarning.set(keiyoushi.contentWarning)
            this.extensionLib.set(EXTENSION_LIB_VERSION)
            this.migratorClass.set(migratorClassProvider)
        }

        val sourceInfoTask = tasks.register<GenerateSourceInfoTask>("generateSourceInfo") {
            this.outputFile.set(layout.buildDirectory.file("keiyoushi-source-info.json"))
        }
        val contentHash = objects.property<String>()

        val proguardConfiguration = configurations.create("proguard") {
            isCanBeConsumed = false
            isCanBeResolved = true
        }
        dependencies { add("proguard", libs.proguard) }

        val providedClasspath = configurations.create("extensionProvidedClasspath") {
            isCanBeConsumed = false
            isCanBeResolved = true
            extendsFrom(configurations.getByName("compileOnly"))
            // Selects the variant of project dependencies such as :stub
            attributes {
                attribute(BuildTypeAttr.ATTRIBUTE, objects.named("release"))
                attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
            }
        }

        val signingConfig = extensions.getByType(ApplicationExtension::class.java).signingConfigs
            .getByName(if (rootProject.file("signingkey.jks").exists()) "release" else "debug")

        androidComponents {
            val bootClasspath = sdkComponents.bootClasspath

            finalizeDsl {
                val suffix = pkgName.get()
                check(APPLICATION_ID_SUFFIX_REGEX.matches(suffix)) {
                    "pkgName '$suffix' is invalid. Expected dot-separated alphanumeric segments (e.g. '$dirSuffix')."
                }
                it.defaultConfig.applicationIdSuffix = suffix
            }

            onVariants { variant ->
                val variantName = variant.name.replaceFirstChar { it.uppercase() }

                variant.sources.manifests.addStaticManifestFile("AndroidManifest.xml")
                variant.sources.manifests.addGeneratedManifestFile(manifestTask) { it.outputFile }

                // Read by core's setAppUserAgent
                mapOf(
                    "EXTENSION_NAME" to keiyoushi.name,
                    "REPO_NAME" to provider { rootProject.name },
                    // Set by GitHub Actions, so a fork's builds link to the fork
                    "REPO_URL" to providers.environmentVariable("GITHUB_REPOSITORY")
                        .orElse("keiyoushi/extensions-source")
                        .map { "https://github.com/$it" },
                ).forEach { (name, value) ->
                    variant.buildConfigFields!!.put(name, value.map { BuildConfigField("String", Json.encodeToString(it), null) })
                }

                val filenameProvider = versionNameProvider.map { "tachiyomi-${pkgName.get()}-v$it" }

                variant.outputs.forEach { output ->
                    output.versionCode.set(androidVersionCodeProvider)
                    output.versionName.set(versionNameProvider)
                    @Suppress("UnstableApiUsage")
                    output.outputFileName.set(filenameProvider.map { "$it.apk" })
                }

                if (variant.buildType == "release") {
                    val externalLibs = providedClasspath.incoming.artifactView {
                        attributes.attribute(ARTIFACT_TYPE_ATTRIBUTE, "android-classes-jar")
                    }.files

                    val createTask = tasks.register<CreateExtensionJarTask>("create${variantName}ExtensionJar") {
                        libraryClasspath.from(externalLibs, bootClasspath)
                        proguardConfigFile.set(layout.buildDirectory.file("outputs/mapping/${variant.name}/configuration.txt"))
                        manifestFile.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                        apkDir.set(variant.artifacts.get(SingleArtifact.APK))
                        proguardClasspath.from(proguardConfiguration)
                        outputJar.set(layout.buildDirectory.file("intermediates/extension_jar/${variant.name}/unsigned.jar"))
                    }

                    variant.artifacts.forScope(ScopedArtifacts.Scope.ALL)
                        .use(createTask)
                        .toGet(
                            ScopedArtifact.CLASSES,
                            CreateExtensionJarTask::jars,
                            CreateExtensionJarTask::dirs,
                        )

                    val signTask = tasks.register<SignExtensionJarTask>("sign${variantName}ExtensionJar") {
                        inputJar.set(createTask.flatMap { it.outputJar })
                        signingConfig.storeFile?.let { keystore.from(it) }
                        storePassword.set(signingConfig.storePassword.orEmpty())
                        keyAlias.set(signingConfig.keyAlias.orEmpty())
                        keyPassword.set(signingConfig.keyPassword.orEmpty())
                        minSdkVersion.set(kei.versions.android.sdk.min.map { it.toInt() })
                        outputJar.set(layout.buildDirectory.file(filenameProvider.map { "outputs/jar/${variant.name}/$it.jar" }))
                    }

                    val contentHashTask = tasks.register<ComputeContentHashTask>("compute${variantName}ContentHash") {
                        apkDir.set(variant.artifacts.get(SingleArtifact.APK))
                        extensionJar.set(createTask.flatMap { it.outputJar })
                        manifestFile.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                        outputFile.set(layout.buildDirectory.file("intermediates/content_hash/${variant.name}/hash.txt"))
                    }
                    contentHash.set(contentHashTask.flatMap { it.outputFile }.map { it.asFile.readText() })

                    tasks.matching { it.name == "assemble$variantName" }
                        .configureEach { dependsOn(signTask) }
                }
            }
        }

        dependencies {
            addProvider("implementation", keiyoushi.theme.map { project(":lib-multisrc:$it") })
            implementation(project(":core"))
            compileOnly(libs.bundles.common)
            compileOnly(project(":stub"))
            ksp(project(":compiler"))
            lintChecks(project(":lint-rules"))

            testImplementation(libs.bundles.common)
            testImplementation(project(":stub"))
            testImplementation(libs.junit)
        }

        afterEvaluate {
            val specs = keiyoushi.sources.get()
            check(specs.isNotEmpty()) { "At least one source { } block is required" }

            val extName = keiyoushi.name.get()
            val resolvedSources = specs.map { spec ->
                val name = spec.name.orElse(extName).get()
                val lang = spec.lang.get()
                val baseUrl = spec.resolvedBaseUrl.get().toMetadata()

                val id = spec.id.orElse(
                    providers.provider {
                        computeSourceId(name, lang, spec.versionId.orElse(1).get())
                    },
                ).get()
                ResolvedSource(name, lang, id, baseUrl)
            }
            val translationsFile = project(":core").projectDir.resolve("translations/strings.json")
            extensions.configure<KspExtension> {
                arg("kei_sources", Json.encodeToString<List<ResolvedSource>>(resolvedSources))
                arg("kei_translations", translationsFile.absolutePath)
                migratorClassProvider.orNull?.let { arg("kei_migrator_class", it) }
            }
            tasks.matching { it.name.startsWith("ksp") }.configureEach {
                inputs.file(translationsFile)
            }

            val packageName = "eu.kanade.tachiyomi.extension.${pkgName.get()}"
            val sourceInfos = resolvedSources.map { source ->
                SourceMetadata(
                    id = source.id,
                    name = source.name,
                    lang = source.lang,
                    baseUrl = source.baseUrl.defaultUrl,
                    mirrorUrls = source.baseUrl.mirrors.map { it.url },
                )
            }
            // Proto keiyoushi.gradle.api.ContentWarning: UNSPECIFIED=0, SAFE=1, MIXED=2, NSFW=3 (enum ordinal + 1).
            val contentWarningOrdinal = keiyoushi.contentWarning.get().ordinal + 1

            val sourceInfoJsonProvider = androidVersionCodeProvider.zip(versionNameProvider, ::Pair).zip(contentHash) { (code, name), hash ->
                Json.encodeToString(
                    ExtensionMetadata(
                        // Always the module directory (e.g. "en.example"), even when pkgName
                        // is overridden - the publish pipeline derives the icon path from it.
                        module = dirSuffix,
                        theme = keiyoushi.theme.orNull,
                        packageName = packageName,
                        name = extName,
                        versionCode = code,
                        versionName = name,
                        extensionLib = EXTENSION_LIB_VERSION,
                        contentWarning = contentWarningOrdinal,
                        sources = sourceInfos,
                        contentHash = hash,
                    ),
                )
            }
            sourceInfoTask.configure { content.set(sourceInfoJsonProvider) }
            tasks.named("assembleRelease").configure { dependsOn(sourceInfoTask) }

            tasks.withType<PackageAndroidArtifact>().configureEach {
                createdBy.set("")
                doFirst {
                    appMetadata.asFile.orNull?.writeText("")
                }
            }
        }
    }
}

private val APPLICATION_ID_SUFFIX_REGEX = Regex("""^\w+(\.\w+)+$""")

private fun computeSourceId(name: String, lang: String, versionId: Int = 1): Long {
    val key = "${name.lowercase()}/$lang/$versionId"
    val bytes = java.security.MessageDigest.getInstance("MD5").digest(key.toByteArray())
    return (0..7).map { bytes[it].toLong() and 0xff }
        .reduce { acc, l -> (acc shl 8) or l } and Long.MAX_VALUE
}

private fun extractHost(url: String): String? = url.split("://").getOrNull(1)?.split("/")?.first()?.takeIf { it.isNotEmpty() }

private fun specsToFilters(specs: List<ExtensionDeeplink>, defaultHosts: List<String>): List<DeeplinkFilter> = specs.mapNotNull { spec ->
    val hosts = spec.hosts.getOrElse(emptyList()).ifEmpty { defaultHosts }
    val paths = spec.pathPatterns.getOrElse(emptyList())
    if (paths.isNotEmpty()) {
        check(hosts.isNotEmpty()) {
            "deeplink has path patterns but no host could be resolved — set a source baseUrl or specify host() explicitly"
        }
        DeeplinkFilter(hosts, paths)
    } else {
        null
    }
}

private fun Project.android(block: ApplicationExtension.() -> Unit) {
    extensions.configure(block)
}

private fun Project.androidComponents(block: ApplicationAndroidComponentsExtension.() -> Unit) {
    extensions.configure(block)
}
