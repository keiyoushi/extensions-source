import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "CapibaraTraductor"
    versionCode = 5
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://capibaratraductor.com"
    }

    deeplink {
        path("/.*/manga/..*")
    }
}
