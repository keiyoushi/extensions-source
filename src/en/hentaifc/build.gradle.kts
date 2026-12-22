import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiFC"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://hentaifc.com"
    }
}
