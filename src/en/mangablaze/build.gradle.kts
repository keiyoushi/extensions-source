import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaBlaze"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://mangablaze.com"
    }
}
