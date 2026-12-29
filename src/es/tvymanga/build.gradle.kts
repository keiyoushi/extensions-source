import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Tv y Manga"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "es"
        baseUrl {
            custom("https://tvymanga3.com")
        }
    }

    deeplink {
        path("/..*")
    }
}
