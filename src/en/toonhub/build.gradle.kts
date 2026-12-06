import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Toon Hub"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://toon-hub.com"
    }

    deeplink {
        path("/comics/..*")
        path("/en/comics/..*")
    }
}
