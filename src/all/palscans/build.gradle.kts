import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "PALScans"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    listOf("en", "de", "pt-BR").forEach { language ->
        source {
            lang = language
            baseUrl = "https://palscans.org"
        }
    }

    deeplink {
        path("/series/..*")
    }
}

dependencies {
    implementation(project(":lib:i18n"))
}
