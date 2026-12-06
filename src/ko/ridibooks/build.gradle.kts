import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "RidiBooks"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ko"
        baseUrl = "https://ridibooks.com"
    }

    deeplink {
        path("/books/..*")
    }
}
