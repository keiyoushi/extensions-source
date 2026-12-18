import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhwaGalaxy"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "yiimanga"

    source {
        lang = "en"
        baseUrl = "https://manhwagalaxy.com"
    }

    deeplink {
        path("/manhwa/..*")
    }
}
