import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Merlin Manga"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://merlinmanga.com"
        lang = "tr"
    }
}
