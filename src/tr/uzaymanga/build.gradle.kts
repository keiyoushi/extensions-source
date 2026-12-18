import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Uzay Manga"
    versionCode = 43
    contentWarning = ContentWarning.SAFE
    theme = "uzaymanga"

    source {
        lang = "tr"
        baseUrl = "https://uzaymanga.com"
        versionId = 3
    }
}
