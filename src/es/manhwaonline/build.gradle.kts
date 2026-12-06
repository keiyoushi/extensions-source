import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhwaOnline"
    versionCode = 62
    contentWarning = ContentWarning.NSFW

    source {
        lang = "es"
        baseUrl = "https://manhwa-online.com"
    }
}
