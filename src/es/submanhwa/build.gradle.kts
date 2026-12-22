import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Submanhwa"
    versionCode = 6
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://submanhwa.com"
    }

    deeplink {
        path("/serie/..*")
    }
}
