import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nona Fansub"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://nonafansub.com"
        lang = "tr"
    }
}
