import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Solaris Scans"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://solaris-scans.fr"
        lang = "fr"
    }

    deeplink {
        path("/manga/..*")
    }
}
