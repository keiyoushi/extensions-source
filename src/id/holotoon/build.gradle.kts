import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Holotoon"
    versionCode = 6
    contentWarning = ContentWarning.MIXED

    source {
        lang = "id"
        baseUrl = "https://holodek.run"
    }

    deeplink {
        path("/comic/..*")
    }
}
