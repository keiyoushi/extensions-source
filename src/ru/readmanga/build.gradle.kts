import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ReadManga"
    versionCode = 50
    contentWarning = ContentWarning.SAFE
    theme = "grouple"

    source {
        baseUrl {
            custom("https://a.zazaza.me")
        }
        lang = "ru"
        id = 5L
    }
}
