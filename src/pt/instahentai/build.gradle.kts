import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Instahentai"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://instahentai.com"
        lang = "pt-BR"
    }

    deeplink {
        path("/serie/..*")
        path("/ler/..*")
    }
}
