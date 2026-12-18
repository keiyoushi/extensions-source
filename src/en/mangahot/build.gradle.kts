import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaHot"
    theme = "madara"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://mangahot.org"
        lang = "en"
    }
}
