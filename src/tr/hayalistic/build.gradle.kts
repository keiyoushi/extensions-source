import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hayalistic"
    versionCode = 72
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://hayalistic.online"
    }

    deeplink {
        path("/series/..*")
        path("/manga/..*")
    }
}
