import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dashtoon"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://dashtoon.com"
    }

    deeplink {
        path("/comics/read/..*")
    }
}
