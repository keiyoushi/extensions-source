import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Brasil Hentai"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "pt-BR"
        baseUrl = "https://brasilhentai.com"
    }

    deeplink {
        host("brasilhentai.com")
        path("/..*")
    }
}
