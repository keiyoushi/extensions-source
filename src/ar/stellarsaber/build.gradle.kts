import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "StellarSaber"
    versionCode = 36
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ar"
        baseUrl = "https://stellarsaber.pro"
    }

    deeplink {
        path("/manga/..*")
    }
}
