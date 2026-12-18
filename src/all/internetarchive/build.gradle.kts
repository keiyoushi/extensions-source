import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Internet Archive"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "all"
        baseUrl = "https://archive.org"
    }

    deeplink {
        path("/details/..*")
        path("/download/..*")
        path("/stream/..*")
    }
}
