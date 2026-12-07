import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Shiro Doujin"
    versionCode = 2
    contentWarning = ContentWarning.NSFW
    theme = "zmanga"

    source {
        lang = "id"
        baseUrl = "https://shirodoujin.com"
    }
}
