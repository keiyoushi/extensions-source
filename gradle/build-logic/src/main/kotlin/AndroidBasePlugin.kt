import com.android.build.api.dsl.ApplicationDefaultConfig
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.DefaultConfig
import com.android.build.api.dsl.LibraryDefaultConfig
import io.github.keiyoushi.gradle.internal.configurations.configureKotlin
import io.github.keiyoushi.gradle.internal.extensions.kei
import io.github.keiyoushi.gradle.internal.extensions.spotlessTaskName
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import java.io.File

@Suppress("UNUSED")
class AndroidBasePlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        configureKotlin()

        android {
            compileSdk = kei.versions.android.sdk.compile.get().toInt()

            defaultConfig {
                minSdk = kei.versions.android.sdk.min.get().toInt()
                if (this is ApplicationDefaultConfig) {
                    targetSdk = kei.versions.android.sdk.target.get().toInt()
                }

                val proguardFile = file("proguard-rules.pro")
                if (proguardFile.exists()) {
                    when (this) {
                        is ApplicationDefaultConfig -> proguardFile(proguardFile)
                        is LibraryDefaultConfig -> consumerProguardFiles(proguardFile)
                    }
                }
            }

            // Lint 32.5.1's HTML syntax highlighter throws StringIndexOutOfBoundsException on a raw string
            // ending in a quote followed by a backtick in a string (`"""x"""" + "`"`), failing lintReport:
            // https://issuetracker.google.com/issues/584806755
            lint.htmlReport = false

            // Warnings never fail lint, so print them where contributors look
            lint.textReport = true
            lint.textOutput = File("stdout")
            // Both target the manifest the build generates, which no extension can change
            lint.disable += setOf("DataExtractionRules", "AppLinkWarning")
        }

        tasks.getByName("preBuild").dependsOn(spotlessTaskName())
    }
}

private fun Project.android(block: CommonExtension.() -> Unit) {
    extensions.configure(block)
}

private fun CommonExtension.defaultConfig(block: DefaultConfig.() -> Unit) {
    defaultConfig.apply(block)
}
