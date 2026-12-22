import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "CapibaraTraductor"
    versionCode = 6
    contentWarning = ContentWarning.MIXED
    pkgName = "es.capibaratraductor"

    source {
        lang = "es"
        baseUrl = "https://capibaratraductor.com"
    }

    deeplink {
        path("/.*/manga/..*")
        path("/red/.*/manga/..*")
    }
}
