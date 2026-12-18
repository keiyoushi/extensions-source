import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Gangan Online"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://www.ganganonline.com"
    }
}
