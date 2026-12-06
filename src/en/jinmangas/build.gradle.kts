import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Jinmangas"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://mangafree.info"
    }
}
