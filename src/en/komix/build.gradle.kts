import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Komix"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://komix.to"
    }

    deeplink {
        path("/title/..*")
    }
}
