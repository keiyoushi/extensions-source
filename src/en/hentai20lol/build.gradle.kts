import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai20 (Unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "yiimanga"

    source {
        lang = "en"
        baseUrl = "https://hentai20.lol"
    }

    deeplink {
        path("/manga/..*")
    }
}
