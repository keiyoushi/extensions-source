import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "The Hentai"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "pt-BR"
        baseUrl = "https://thehentai.net"
    }

    source {
        lang = "en"
        baseUrl = "https://en.thehentai.net"
    }

    deeplink {
        path("/..*")
    }
}
