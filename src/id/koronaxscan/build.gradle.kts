import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "KoronaxScan"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "id"
        baseUrl = "https://project.koronaxscan.my.id"
    }

    deeplink {
        path("/detail/..*")
        path("/episode/..*")
        path("/reader/..*")
    }
}
