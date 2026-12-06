import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SpoilerPlus"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl {
            custom("https://spoilerplus.sc")
        }
    }

    deeplink {
        path("/..*-raw-free/.*")
    }
}
