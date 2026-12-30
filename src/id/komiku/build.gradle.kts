import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Komiku"
    versionCode = 6
    contentWarning = ContentWarning.SAFE

    source {
        lang = "id"
        baseUrl = "https://komiku.to"
    }

    deeplink {
        path("/manga/..*")
    }
}
