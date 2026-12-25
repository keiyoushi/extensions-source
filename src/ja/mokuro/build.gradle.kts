import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mokuro"
    versionCode = 10
    contentWarning = ContentWarning.MIXED

    deeplink {
        host("mokuro.moe")
        path("/catalog.*")
        path("/mokuro-reader/..*")
    }

    source {
        lang = "ja"
        baseUrl = "https://mokuro.moe"
    }
}
