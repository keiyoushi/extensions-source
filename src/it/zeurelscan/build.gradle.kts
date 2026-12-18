import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ZeurelScan"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "it"
        baseUrl = "https://www.zeurelscan.com"
    }
}
