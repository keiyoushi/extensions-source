import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "AnimeShinigami"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://www.animeshinigami.com"
        lang = "it"
    }
}
