import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga168"
    versionCode = 6
    contentWarning = ContentWarning.MIXED

    source {
        lang = "th"
        baseUrl = "https://manga168x.com"

        deeplink {
            path("/manga/..*")
        }
    }
}
