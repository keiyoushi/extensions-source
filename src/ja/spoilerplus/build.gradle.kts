import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SpoilerPlus"
    versionCode = 2
    contentWarning = ContentWarning.MIXED
    theme = "spoilerplus"

    source {
        lang = "ja"
        baseUrl {
            custom("https://spoilerplus.sc")
        }
    }

    deeplink {
        path("/..*")
    }
}
