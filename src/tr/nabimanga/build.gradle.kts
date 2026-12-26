import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NabiManga"
    theme = "sniperreader"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://nabimanga.com"
    }
}
