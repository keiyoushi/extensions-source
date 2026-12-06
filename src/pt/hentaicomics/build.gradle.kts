import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai Comics"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "pt"
        baseUrl = "https://hentaicomics.biz"
    }
}
