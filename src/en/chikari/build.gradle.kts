import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Chikari"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://chikari.moe"
    }

    deeplink {
        path("/series/..*")
    }
}
