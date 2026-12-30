import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nano-Manga"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "th"
        baseUrl = "https://nano-manga.com"
    }
}
