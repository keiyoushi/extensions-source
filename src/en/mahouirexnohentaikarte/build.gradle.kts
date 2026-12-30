import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mahouirexnohentaikarte"
    versionCode = 58
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://mahouirexnohentaikarte.com"
    }
}
