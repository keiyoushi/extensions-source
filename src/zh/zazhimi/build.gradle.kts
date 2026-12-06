import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Zazhimi"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        name = "杂志迷"
        lang = "zh"
        baseUrl = "https://www.zazhimi.net"
    }
}
