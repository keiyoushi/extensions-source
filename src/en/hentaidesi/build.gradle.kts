import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai Desi"
    theme = "mangathemesia"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://hentaidesi.com"
        lang = "en"
    }
}
