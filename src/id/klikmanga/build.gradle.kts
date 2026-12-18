import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KlikManga"
    versionCode = 5
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "id"
        baseUrl = "https://klikmanga.org"
    }
}
