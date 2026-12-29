import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Rocks Manga"
    versionCode = 64
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ar"
        baseUrl = "https://rocksmanga.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
