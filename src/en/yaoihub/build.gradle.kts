import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Yaoihub"
    versionCode = 70
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://yaoihub.me"
    }
}
