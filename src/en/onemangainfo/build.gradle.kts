import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "OneManga.info"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "mangahub"

    source {
        lang = "en"
        baseUrl = "https://onemanga.info"
        versionId = 2
    }
}
