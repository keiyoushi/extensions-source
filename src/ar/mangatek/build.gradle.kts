import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaTek"
    versionCode = 17
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ar"
        baseUrl = "https://mangatek.com"
    }

    deeplink {
        path("/manga/..*")
        path("/reader/..*")
    }
}
