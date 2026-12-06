import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "YuriGarden"
    versionCode = 15
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl = "https://yurigarden.moe"
    }

    deeplink {
        path("/comic/..*")
    }
}
