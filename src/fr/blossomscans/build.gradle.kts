import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Blossom Scans"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://blossom-scans.com"
        lang = "fr"
    }

    deeplink {
        path("/serie/..*")
    }
}
