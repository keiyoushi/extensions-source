import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "QuaDaoCute"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "vi"
        baseUrl {
            custom("https://qadcuteo.cc")
        }
    }

    deeplink {
        path("/manga/..*")
    }
}
