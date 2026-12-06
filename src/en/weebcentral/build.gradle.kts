import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Weeb Central"
    versionCode = 27
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://weebcentral.com"
    }

    deeplink {
        host("weebcentral.com")
        path("/series/..*")
    }
}
