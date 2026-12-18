import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai Tokyo"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "gattsu"

    source {
        lang = "pt-BR"
        baseUrl = "https://hentaitokyo.net"
    }
}
