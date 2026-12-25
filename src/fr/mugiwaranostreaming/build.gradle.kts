import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mugiwara-no Streaming"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://www.mugiwara-no-streaming.com"
        lang = "fr"
    }

    deeplink {
        path("/catalogue/..*")
    }
}
