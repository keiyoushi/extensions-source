import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MintManga"
    versionCode = 48
    contentWarning = ContentWarning.MIXED
    theme = "grouple"

    source {
        baseUrl {
            custom("https://2.mintmanga.one")
        }
        lang = "ru"
        id = 6L
    }
}
