import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaHub"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "ar"
        baseUrl = "https://mangaxhentai.com"
        versionId = 2
    }
}
