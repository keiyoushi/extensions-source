import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai Crot"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "oceanwp"

    source {
        lang = "id"
        baseUrl = "https://hentaicrot.com"
    }
}
