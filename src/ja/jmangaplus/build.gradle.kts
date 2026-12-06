import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Jmanga.plus"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "zing"

    source {
        lang = "ja"
        baseUrl {
            custom("https://jmanga.at")
        }
    }

    deeplink {
        path("/manga-raw/..*")
        path("/manga-genre/..*")
    }
}
