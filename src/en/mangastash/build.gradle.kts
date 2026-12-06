import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangastash"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://mangastash.org"
        lang = "en"
    }

    deeplink {
        path("/..*/")
        path("/..*/chapter-..*")
    }
}
