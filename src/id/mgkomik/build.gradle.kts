import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MG Komik"
    versionCode = 82
    contentWarning = ContentWarning.SAFE

    source {
        lang = "id"
        baseUrl = "https://one.mgkomik.to"
        versionId = 2
    }

    deeplink {
        path("/komik/..*")
    }
}
