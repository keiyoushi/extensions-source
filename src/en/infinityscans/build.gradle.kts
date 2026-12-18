import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "InfinityScans"
    versionCode = 18
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://infinityscans.org"
        versionId = 2
    }

    deeplink {
        path("/comic/..*")
    }
}
