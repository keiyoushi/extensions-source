import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "lHentai (unoriginal)"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "es"
        baseUrl = "https://lhentai.com"
    }

    deeplink {
        path("/g/..*")
        path("/tag/..*")
        path("/artist/..*")
    }
}
