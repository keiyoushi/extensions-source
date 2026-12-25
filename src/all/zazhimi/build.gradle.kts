import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Zazhimi"
    pkgName = "zh.zazhimi"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        name = "杂志迷"
        lang = "all"
        baseUrl = "https://www.zazhimi.net"
        id = 6466445276541048432
    }
}
