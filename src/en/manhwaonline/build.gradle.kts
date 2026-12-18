import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhwaOnline"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "yiimanga"

    source {
        lang = "en"
        baseUrl = "https://manhwaonline.org"
    }

    deeplink {
        path("/manga/..*")
    }
}
