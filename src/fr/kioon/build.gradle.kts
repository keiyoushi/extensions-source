import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Ki-oon"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "fr"
        baseUrl = "https://ki-oon.com"
    }

    deeplink {
        path("/series/..*")
        path("/lecture-en-ligne/..*")
    }
}
