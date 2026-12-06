import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Can"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "mangathemesia"

    source {
        lang = "id"
        baseUrl = "https://mangacanblog.com"
    }
}
