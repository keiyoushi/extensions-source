import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "vomic"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "zh"
        baseUrl = "https://vomicmh.com"
        versionId = 2
    }

    deeplink {
        host("vomicmh.com")
        host("www.vomicmh.com")
        path("/detail/..*")
        path("/chapter/..*")
    }
}
