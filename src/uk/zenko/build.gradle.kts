import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Zenko"
    versionCode = 12
    contentWarning = ContentWarning.MIXED

    source {
        lang = "uk"
        baseUrl = "https://zenko.online"
    }

    deeplink {
        path("/titles/..*")
    }
}
