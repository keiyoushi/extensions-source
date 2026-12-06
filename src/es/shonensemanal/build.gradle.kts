import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Shonen Semanal"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        name = "El Shonen Semanal"
        baseUrl = "https://mangas.shonensemanal.cc"
        lang = "es"
    }

    deeplink {
        path("/manga/..*")
    }
}
