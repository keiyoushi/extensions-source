import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Pluma Comics"
    versionCode = 53
    contentWarning = ContentWarning.SAFE

    source {
        lang = "pt-BR"
        baseUrl = "https://plumacomics.cloud"
        versionId = 6
    }
}
