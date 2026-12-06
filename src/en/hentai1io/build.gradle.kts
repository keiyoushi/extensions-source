import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai1.io"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://hentai1.io"
        lang = "en"
    }
}
