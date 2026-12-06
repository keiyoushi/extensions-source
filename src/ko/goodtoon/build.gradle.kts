import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "GoodToon"
    versionCode = 4
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "ko"
        baseUrl {
            custom("https://www.goodtoon010.com")
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
