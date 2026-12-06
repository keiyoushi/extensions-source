import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiXDickgirl"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "madara"

    source {
        lang = "en"
        baseUrl = "https://hentaixdickgirl.com"
    }
}
