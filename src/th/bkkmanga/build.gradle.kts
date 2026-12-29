import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Bkkmanga"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "th"
        baseUrl = "https://bkkmanga.com"
    }
}
