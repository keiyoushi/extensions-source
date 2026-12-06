import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manwame"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "zh"
        baseUrl = "https://manwame.com"
    }

    deeplink {
        path("/book/..*")
    }
}
