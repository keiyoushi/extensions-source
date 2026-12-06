import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "RokuHentai"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        name = "Roku Hentai"
        lang = "all"
        baseUrl = "https://rokuhentai.com"
    }
}
