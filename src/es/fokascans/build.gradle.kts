import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "FokaScans"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "es"
        baseUrl = "https://fokascans.pages.dev"
    }

    deeplink {
        path("/manga/..*")
        path("/sbs/..*")
    }
}
