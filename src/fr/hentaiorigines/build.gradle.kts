import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai Origines"
    versionCode = 54
    contentWarning = ContentWarning.NSFW
    theme = "origines"

    source {
        lang = "fr"
        baseUrl = "https://hentai-origines.com"
    }
}
