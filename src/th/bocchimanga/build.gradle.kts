import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BocchiManga"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "th"
        baseUrl = "https://bocchi-manga.blogspot.com"
    }

    deeplink {
        path("/..*/..*/..*.html")
    }
}
