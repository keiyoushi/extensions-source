import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Catharsis World"
    versionCode = 12
    theme = "catharsis"
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl {
            custom("https://newcatharsis.dig-it.info")
        }
        versionId = 3
    }

    deeplink {
        path("/manga/..*")
    }
}
