import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KuroMangas"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "pt-BR"
        baseUrl = "https://kuromangas.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
