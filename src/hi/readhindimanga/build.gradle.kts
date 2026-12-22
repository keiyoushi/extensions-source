import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Read Hindi Manga"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://readhindimanga.app"
        lang = "hi"
    }

    deeplink {
        path("/manga/..*")
    }
}
