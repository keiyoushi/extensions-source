import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Drope Scan"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "pt-BR"
        baseUrl = "https://beta.dropescan.com"
    }

    deeplink {
        path("/obras/..*")
    }
}
