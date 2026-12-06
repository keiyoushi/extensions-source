import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Chikari"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://chikari.moe"
    }

    deeplink {
        path("/series/..*")
    }
}
