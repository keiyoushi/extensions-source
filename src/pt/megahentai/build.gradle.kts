import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MegaHentai"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "pt-BR"
        baseUrl = "https://megahentai.biz"
    }

    deeplink {
        path("/ler-online/..*")
        path("/ler/..*")
    }
}
