import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manhwa-raw"
    versionCode = 4
    contentWarning = ContentWarning.NSFW // or MIXED, please confirm
    theme = "madara"

    source {
        lang = "all"
        baseUrl = "https://manhwa-raw.com"
    }
}
