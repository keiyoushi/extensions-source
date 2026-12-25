import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaBlackCat"
    pkgName = "th.onemanga"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "th"
        baseUrl = "https://mangablackcat.com"
        id = 2248402620929558947L
    }

    deeplink {
        path("/manga/..*")
    }
}
