import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NovelDex"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "vinetheme"

    source {
        lang = "en"
        baseUrl = "https://noveldex.io"
    }
}
