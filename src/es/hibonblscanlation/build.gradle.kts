import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hibon BL Scanlation"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "zeistmanga"

    source {
        lang = "es"
        baseUrl = "https://hibon-bl.blogspot.com"
    }

    deeplink {
        path("/search/label/..*")
    }
}
