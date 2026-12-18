import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Top Manhua"
    versionCode = 7
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://mangatop.org"
    }
}
