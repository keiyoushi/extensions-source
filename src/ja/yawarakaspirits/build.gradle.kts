import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Yawaraka Spirits"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        name = "やわらかスピリッツ"
        lang = "ja"
        baseUrl = "https://yawaspi.com"
    }

    deeplink {
        path("/..*")
    }
}
