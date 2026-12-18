import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Super Hentai"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "pt-BR"
        baseUrl = "https://superhentai.blog"
    }

    deeplink {
        path("/..*")
    }
}
