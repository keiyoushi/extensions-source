import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai Lek"
    versionCode = 4
    contentWarning = ContentWarning.NSFW

    source {
        name = "هنتاي ليك"
        lang = "ar"
        baseUrl = "https://hentailek.com"
    }
}
