import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Magus Manga"
    versionCode = 77
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://magustoon.org"
        lang = "en"
        // Moved from Keyoapp to Iken
        versionId = 3
    }

    deeplink {
        path("/series/..*")
    }
}
