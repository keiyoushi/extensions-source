import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ori Manga"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "initmanga"

    source {
        lang = "tr"
        baseUrl = "https://orimanga.net"
    }
}
