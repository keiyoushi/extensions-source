import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga-Scantrad"
    versionCode = 5
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "fr"
        baseUrl = "https://manga-scantrad.com"
    }
}
