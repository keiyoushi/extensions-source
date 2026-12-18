import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Yurivan"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://www.yurivan.com"
        lang = "en"
    }

    deeplink {
        path("/story/..*")
    }
}
