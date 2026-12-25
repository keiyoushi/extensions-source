import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Rawfree"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "zing"

    source {
        lang = "ja"
        baseUrl {
            custom("https://rawfree.mobi")
        }
    }

    deeplink {
        path("/..*")
    }
}
