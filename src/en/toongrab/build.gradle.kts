import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ToonGrab"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://toongrab.com"
        lang = "en"
    }

    deeplink {
        path("/manga/..*")
    }
}
