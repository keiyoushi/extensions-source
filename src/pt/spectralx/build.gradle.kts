import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SpectralX"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "pt-BR"
        baseUrl = "https://spectralx.site"
    }

    deeplink {
        path("/manga/..*")
        path("/reader/manga/..*")
    }
}
