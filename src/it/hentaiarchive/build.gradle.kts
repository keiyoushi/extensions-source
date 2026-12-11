import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiArchive"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "it"
        baseUrl = "https://www.hentai-archive.com"
    }
}
