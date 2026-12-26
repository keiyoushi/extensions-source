import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiXYuri"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://hentaixyuri.com"
    }
}
