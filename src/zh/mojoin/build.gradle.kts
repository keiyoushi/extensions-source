import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MOJOIN"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "zh"
        baseUrl = "https://mojoin.com"
    }

    deeplink {
        host("mojoin.com")
        host("www.mojoin.com")
        path("/comics/..*")
    }
}
