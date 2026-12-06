import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hattori Scans"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://hattoriscans.com"
        lang = "tr"
    }

    deeplink {
        path("/manga/..*")
    }
}
