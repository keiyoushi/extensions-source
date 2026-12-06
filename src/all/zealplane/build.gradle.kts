import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ZealPlane"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "all"
        baseUrl = "https://www.zealplane.com"
    }

    deeplink {
        path("/details/..*")
    }
}
