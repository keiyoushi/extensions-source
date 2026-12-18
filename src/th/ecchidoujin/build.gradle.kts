import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ecchi-Doujin"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "mangathemesia"

    source {
        lang = "th"
        baseUrl = "https://ecchi-doujin.com"
    }
}
