import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Sunset Manga"
    versionCode = 57
    contentWarning = ContentWarning.MIXED

    source {
        lang = "tr"
        baseUrl = "https://sunsetscans.com.tr"
        versionId = 1
    }

    deeplink {
        path("/manga/..*")
    }
}
