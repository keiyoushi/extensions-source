import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Webtoonia"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://webtoonia.fun"
        lang = "tr"
    }
}
