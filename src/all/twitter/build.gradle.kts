import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "X/Twitter"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "all"
        baseUrl = "https://x.com"
    }

    deeplink {
        host("x.com")
        host("twitter.com")
        path("/..*")
    }
}
