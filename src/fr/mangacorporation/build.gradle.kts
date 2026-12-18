import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga-Corporation"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "pizzareader"

    source {
        lang = "fr"
        baseUrl = "https://manga-corporation.com"
    }
}
