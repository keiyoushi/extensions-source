import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "TheManga"
    versionCode = 51
    contentWarning = ContentWarning.MIXED

    source {
        lang = "id"
        baseUrl = "https://themanga.site"
    }

    deeplink {
        path("/manga/..*")
    }
}
