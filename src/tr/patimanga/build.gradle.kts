import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Pati Manga"
    versionCode = 3
    contentWarning = ContentWarning.SAFE
    theme = "yomiko"

    source {
        lang = "tr"
        baseUrl = "https://www.patimanga.com"
    }
}
