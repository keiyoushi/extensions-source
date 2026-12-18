import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Xasiat Albums"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        name = "XAsiat Albums"
        lang = "all"
        baseUrl = "https://www.xasiat.com"
    }
}
