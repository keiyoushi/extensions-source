import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Amar Chitra Katha"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://www.amarchitrakatha.com"
    }

    deeplink {
        path("/webcomic/..*")
    }
}
