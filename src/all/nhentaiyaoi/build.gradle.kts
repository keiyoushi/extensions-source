import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "nHentai Yaoi"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://nhentaiyaoi.com"
        lang = "all"
    }

    deeplink {
        host("nhentaiyaoi.com")
        host("www.nhentaiyaoi.com")
        path("/.*/..*")
    }
}
