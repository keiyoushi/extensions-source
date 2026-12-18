import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Faust"
    versionCode = 6
    contentWarning = ContentWarning.MIXED

    source {
        lang = "uk"
        baseUrl = "https://faust-web.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
