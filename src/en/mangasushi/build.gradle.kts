import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangasushi"
    versionCode = 3
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://mangasushi.org"
    }
}
