import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangaraw.best"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://mangaraw.best"
    }

    deeplink {
        path("/raw/..*")
        path("/manga/..*")
    }
}
