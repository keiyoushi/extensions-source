import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "RavenManga"
    versionCode = 8
    contentWarning = ContentWarning.SAFE

    source {
        lang = "es"
        baseUrl = "https://raventard.xyz"
    }
}
