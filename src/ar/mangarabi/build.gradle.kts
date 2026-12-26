import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangarabi"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ar"
        baseUrl = "https://mangarabi.com"
    }

    deeplink {
        path("/manga/..*")
        path("/read/..*")
    }
}
