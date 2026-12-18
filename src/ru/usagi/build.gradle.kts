import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Usagi"
    versionCode = 2
    contentWarning = ContentWarning.SAFE
    theme = "grouple"

    source {
        baseUrl {
            custom("https://web.usagi.one")
        }
        lang = "ru"
    }
}
