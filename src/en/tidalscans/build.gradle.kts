import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Tidal Scans"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://tidalscans.com"
        lang = "en"
    }

    deeplink {
        path("/series/..*")
    }
}
