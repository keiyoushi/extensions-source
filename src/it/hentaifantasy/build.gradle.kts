import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiFantasy"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "it"
        baseUrl = "https://hentaifantasy.it"
    }
}
