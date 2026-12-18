import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Webdex Scans"
    versionCode = 57
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://webdexscans.com"
        // Bump versionId to force entry migration as URL fields changed to UUIDs.
        versionId = 3
    }

    deeplink {
        path("/series/..*")
    }
}
