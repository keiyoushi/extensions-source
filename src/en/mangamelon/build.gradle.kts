import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaMelon"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://mangamelon.com"
        lang = "en"
    }

    deeplink {
        path("/manga/..*")
        path("/chapter/..*")
    }
}
