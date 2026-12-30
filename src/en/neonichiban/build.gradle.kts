import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Neon Ichiban"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://neonichiban.com"
    }

    deeplink {
        path("/series-run/..*")
        path("/series/..*")
        path("/item/..*")
    }
}
