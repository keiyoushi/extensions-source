import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangafree"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://mangafree.info"
    }
}
