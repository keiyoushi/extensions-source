import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Asura Scans"
    versionCode = 72
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://asurascans.com"
    }

    deeplink {
        path("/comics/..*")
    }
}
