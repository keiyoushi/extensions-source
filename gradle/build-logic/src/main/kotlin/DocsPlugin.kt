import io.github.keiyoushi.gradle.internal.extensions.alias
import io.github.keiyoushi.gradle.internal.extensions.libs
import io.github.keiyoushi.gradle.internal.extensions.plugins
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.jetbrains.dokka.gradle.DokkaExtension
import org.jetbrains.dokka.gradle.engine.parameters.VisibilityModifier

/**
 * Generates a module's API reference from its KDoc with Dokka. The root project aggregates the modules into one site:
 * `./gradlew :dokkaGenerate` writes `build/dokka/html`. Any Dokka warning, such as an unresolved KDoc link, fails the
 * task.
 */
@Suppress("UNUSED")
class DocsPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        plugins {
            alias(libs.plugins.dokka)
        }

        val path = projectDir.relativeTo(rootDir).invariantSeparatorsPath
        extensions.configure<DokkaExtension> {
            if (project == rootProject) {
                moduleName.set("Keiyoushi")
            }
            dokkaSourceSets.configureEach {
                documentedVisibilities(VisibilityModifier.Public, VisibilityModifier.Protected)
                sourceLink {
                    localDirectory.set(projectDir)
                    remoteUrl("https://github.com/keiyoushi/extensions-source/blob/main/$path")
                }
            }
            dokkaPublications.configureEach {
                failOnWarning.set(true)
            }
        }
    }
}
