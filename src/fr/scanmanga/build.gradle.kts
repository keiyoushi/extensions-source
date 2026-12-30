import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Scan-Manga"
    versionCode = 6
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://m.scan-manga.com"
        lang = "fr"
    }

    deeplink {
        host("m.scan-manga.com")
        host("www.scan-manga.com")
        // Only manga pages start with a digit; chapter and team links can't be opened
        for (digit in 1..9) {
            path("/$digit.*/..*\\.html")
        }
    }
}
