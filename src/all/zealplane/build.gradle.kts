import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ZealPlane"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://www.zealplane.com"
        lang = "all"
    }

    deeplink {
        path("/details/..*")
        path("/viewer/..*")
    }
}
