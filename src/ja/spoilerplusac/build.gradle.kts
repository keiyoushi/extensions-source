import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SpoilerPlus (unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "spoilerplus"

    source {
        lang = "ja"
        baseUrl {
            custom("https://spoilerplus.ac")
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
