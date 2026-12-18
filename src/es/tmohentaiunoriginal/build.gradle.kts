import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TMOHentai (unoriginal)"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "es"
        baseUrl = "https://tmohentai.app"
    }

    deeplink {
        host("tmohentai.app")
        host("www.tmohentai.app")
        path("/library/..*")
    }
}
