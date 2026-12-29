import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ONF MANGAS"
    versionCode = 15
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://onfmangas.com"
    }

    deeplink {
        host("onfmangas.com")
        host("www.onfmangas.com")
        path("/manga/..*")
        path("/lector/..*")
    }
}
