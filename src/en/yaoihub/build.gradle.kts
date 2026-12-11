import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Yaoihub"
    versionCode = 67
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://yaoihub.io"
    }
}
