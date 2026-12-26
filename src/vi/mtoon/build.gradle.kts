import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MToon"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "vi"
        baseUrl {
            custom("https://mtoon.win")
        }
    }

    deeplink {
        path("/truyen/..*")
    }
}
