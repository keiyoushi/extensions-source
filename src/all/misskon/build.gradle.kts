import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MissKon"
    versionCode = 6
    contentWarning = ContentWarning.NSFW

    source {
        lang = "all"
        baseUrl = "https://misskon.com"
    }
}
