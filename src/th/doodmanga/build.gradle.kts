import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Doodmanga"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "th"
        baseUrl = "https://www.doodmanga.com"
    }
}
