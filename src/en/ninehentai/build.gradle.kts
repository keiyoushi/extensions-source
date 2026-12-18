import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NineHentai"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://9hentai.so"
    }

    deeplink {
        path("/g/..*")
    }
}
