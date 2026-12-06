import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ComixTopia"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        name = "ComixTopia"
        lang = "uk"
        baseUrl = "https://comixtopia.in.ua"
    }

    deeplink {
        path("/titles/..*")
    }
}
