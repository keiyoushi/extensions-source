import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Komik Dewasa Art"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "mangathemesia"

    source {
        lang = "id"
        baseUrl = "https://komikdewasa.art"
    }
}
