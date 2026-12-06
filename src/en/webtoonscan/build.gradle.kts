import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "WebtoonScan"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://webtoonscan.org"
    }
}
