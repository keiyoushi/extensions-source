import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "SeiManga"
    versionCode = 2
    contentWarning = ContentWarning.MIXED
    theme = "grouple"

    source {
        baseUrl {
            custom("https://1.seimanga.me")
        }
        lang = "ru"
    }
}
