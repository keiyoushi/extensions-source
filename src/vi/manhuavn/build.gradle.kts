import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManhuaVN"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "vi"
        baseUrl {
            custom("https://manhuavn2.com")
        }
    }

    deeplink {
        path("/..*")
    }
}
