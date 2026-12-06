import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Loco Rabia Zine"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://locorabia.myportfolio.com"
        lang = "es"
    }

    deeplink {
        path("/..*")
    }
}
