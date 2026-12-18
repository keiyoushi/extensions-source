import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nemesis scans"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        name = "Nemesisscans"
        lang = "tr"
        baseUrl = "https://nemesisscans.com"
    }

    deeplink {
        path("/series/..*")
    }
}
