import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai Fusion"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    source {
        lang = "pt"
        baseUrl = "https://hentaifusion.me"
    }
}
