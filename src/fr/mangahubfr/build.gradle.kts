import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaHub.fr"
    versionCode = 3
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "fr"
        baseUrl = "https://mangahub.fr"
    }
}
