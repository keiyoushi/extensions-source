import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "COMIC FUZ"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://comic-fuz.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
