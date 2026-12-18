import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Komik Dewasa"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "mangathemesia"

    source {
        name = "Komik Dewasak"
        lang = "id"
        baseUrl = "https://komikdewasa.mom"
    }
}
