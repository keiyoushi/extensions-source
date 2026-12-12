import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaDNA"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "yiimadara"

    listOf("en", "all").forEach {
        source {
            lang = it
            baseUrl = "https://mangadna.com"
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
