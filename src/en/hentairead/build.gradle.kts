import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiRead"
    versionCode = 4
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://hentairead.com"
        versionId = 2
    }
}
