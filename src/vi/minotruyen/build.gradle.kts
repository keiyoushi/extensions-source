import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MinoTruyen"
    versionCode = 10
    contentWarning = ContentWarning.MIXED

    deeplink {
        path("/.*")
    }

    source {
        name = "MinoTruyen Manga"
        lang = "vi"
        baseUrl {
            custom("https://minotruyenv5.xyz")
        }
    }

    source {
        name = "MinoTruyen Comics"
        lang = "vi"
        baseUrl {
            custom("https://minotruyenv5.xyz")
        }
    }

    source {
        name = "MinoTruyen Hentai"
        lang = "vi"
        baseUrl {
            custom("https://minotruyenv5.xyz")
        }
    }
}
