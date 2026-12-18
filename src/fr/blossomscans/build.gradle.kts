import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Blossom Scans"
    theme = "blossomscans"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://blossom-scans.fr"
        lang = "fr"
    }

    deeplink {
        host("blossom-scans.fr")
        host("www.blossom-scans.fr")
        path("/serie/..*")
    }
}
