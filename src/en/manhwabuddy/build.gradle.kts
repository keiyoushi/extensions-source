import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhwaBuddy"
    versionCode = 2
    contentWarning = ContentWarning.MIXED
    theme = "yiimanga"

    source {
        lang = "en"
        baseUrl = "https://manhwabuddy.com"
    }

    deeplink {
        path("/manhwa/..*")
    }
}
