import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Zerosum Online"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://zerosumonline.com"
    }
}
