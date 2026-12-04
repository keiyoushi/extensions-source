import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HOMOcdrs"
    versionCode = 20
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

    source {
        lang = "es"
        baseUrl = "https://hmcdrscan.site"
        versionId = 2
    }

    deeplink {
        path("/serie/..*")
        path("/leer/..*")
    }
}
