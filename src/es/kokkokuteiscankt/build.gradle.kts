import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kokkokutei Scan KT"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "zeistmanga"

    source {
        lang = "es"
        baseUrl = "https://kokkokuteisukyankt.blogspot.com"
    }
}
