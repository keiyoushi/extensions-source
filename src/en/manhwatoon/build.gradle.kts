import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manhwa Toon"
    versionCode = 3
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://www.manhwatoon.com"
    }
}
