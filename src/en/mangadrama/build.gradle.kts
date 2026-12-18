import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Drama"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "initmanga"

    source {
        lang = "en"
        baseUrl = "https://mangadrama.com"
    }
}
