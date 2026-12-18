import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lezhin Comics"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ko"
        baseUrl = "https://www.lezhin.com"
    }

    deeplink {
        path("/ko/comic/..*")
    }
}
