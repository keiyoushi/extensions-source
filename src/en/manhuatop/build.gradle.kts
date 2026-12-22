import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhuaTop"
    versionCode = 62
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://manhuatop.org"
    }

    deeplink {
        path("/manhua/..*")
    }
}
