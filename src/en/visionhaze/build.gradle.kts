import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Vision Haze"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://www.visionhaze.com"
        lang = "en"
    }

    deeplink {
        path("/..*")
    }
}
