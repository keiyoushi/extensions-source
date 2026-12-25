import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toomics Korea"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ko"
        baseUrl = "https://m.toomics.com"
    }

    deeplink {
        host("m.toomics.com")
        host("www.toomics.com")
        host("toomics.com")
        path("/webtoon/episode/toon/..*")
        path("/webtoon/detail/code/..*")
    }
}
