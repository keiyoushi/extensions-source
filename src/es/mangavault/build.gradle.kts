import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaVault"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://mangavault.lat"
    }

    deeplink {
        host("mangavault.lat")
        host("www.mangavault.lat")
        path("/manga/..*")
    }
}
