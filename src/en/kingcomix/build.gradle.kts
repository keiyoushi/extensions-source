import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KingComiX"
    versionCode = 3
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://kingcomix.com"
    }
}
