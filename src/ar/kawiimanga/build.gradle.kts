import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kawii Manga"
    versionCode = 6
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://kawaiimanga.org"
        lang = "ar"
    }

    deeplink {
        path("/manga/..*")
    }
}
