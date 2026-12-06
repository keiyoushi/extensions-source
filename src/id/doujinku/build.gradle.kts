import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Doujinku"
    versionCode = 3
    contentWarning = ContentWarning.NSFW
    theme = "mangathemesia"

    source {
        lang = "id"
        baseUrl {
            custom("https://doujinku.org")
        }
    }
}
