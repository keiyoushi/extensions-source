import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Pornhwa.pro"
    theme = "qwikkomik"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://pornhwa.pro"
    }

    deeplink {
        path("/manhwa/..*")
    }
}
