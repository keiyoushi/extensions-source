import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Read Bleach Manga Online"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "mangacatalog"

    source {
        lang = "en"
        baseUrl = "https://ww7.readbleachmanga.com"
    }
}
