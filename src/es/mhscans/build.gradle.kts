import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MHScans"
    versionCode = 74
    contentWarning = ContentWarning.SAFE

    source {
        lang = "es"
        baseUrl = "https://mhscans.com"
        versionId = 2
    }

    deeplink {
        path("/comics/..*")
    }
}
