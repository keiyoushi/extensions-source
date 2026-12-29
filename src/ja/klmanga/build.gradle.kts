import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Klmanga"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "zing"

    source {
        lang = "ja"
        baseUrl {
            custom("https://klmanga.bond")
        }
    }

    deeplink {
        path("/manga-raw/..*")
        path("/manga-genre/..*")
    }
}
