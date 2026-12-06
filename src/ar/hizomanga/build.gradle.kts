import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HizoManga"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        name = "Hizo Manga"
        lang = "ar"
        baseUrl = "https://hizomanga.net"
    }
}
