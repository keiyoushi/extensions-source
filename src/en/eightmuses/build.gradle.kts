import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "8Muses"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "eromuse"

    source {
        lang = "en"
        baseUrl = "https://comics.8muses.com"
    }
}
