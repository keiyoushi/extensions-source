import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MyNimeku"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "id"
        baseUrl = "https://www.mynimeku.com"
    }

    deeplink {
        path("/komik/..*")
    }
}
