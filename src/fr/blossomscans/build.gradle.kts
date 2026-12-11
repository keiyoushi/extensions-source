import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Blossom Scans"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://blossom-scans.fr"
        lang = "fr"
    }

    deeplink {
        path("/serie/..*")
    }
}
