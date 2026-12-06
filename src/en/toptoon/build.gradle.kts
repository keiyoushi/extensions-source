import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toptoon"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://global.toptoon.com"
        lang = "en"
    }

    deeplink {
        path("/content/..*")
    }
}
