import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Arabtaku"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "mangathemesia"

    source {
        lang = "ar"
        baseUrl = "https://arabtaku.com"
    }
}
