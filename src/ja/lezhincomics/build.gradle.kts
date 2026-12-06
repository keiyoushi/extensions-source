import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lezhin Comics"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://lezhin.jp"
        lang = "ja"
    }

    deeplink {
        path("/comic/..*")
    }
}
