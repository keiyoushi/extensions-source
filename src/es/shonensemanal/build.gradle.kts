import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Shonen Semanal"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    libVersion = "1.6"

    source {
        name = "El Shonen Semanal"
        baseUrl = "https://mangas.shonensemanal.cc"
        lang = "es"
    }

    deeplink {
        path("/manga/..*")
    }
}
