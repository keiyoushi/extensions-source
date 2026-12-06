import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LectorXD"
    versionCode = 6
    contentWarning = ContentWarning.SAFE

    source {
        lang = "es"
        baseUrl = "https://lectorxd.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
