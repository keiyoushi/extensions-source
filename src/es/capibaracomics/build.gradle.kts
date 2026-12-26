import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Capibara Comics (ComicFury)"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://capibaracomics.thecomicseries.com"
        lang = "es"
    }

    deeplink {
        path("/archive/..*")
        path("/comics/..*")
    }
}
