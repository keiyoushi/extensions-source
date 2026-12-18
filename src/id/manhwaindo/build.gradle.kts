import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manhwa Indo"
    versionCode = 13
    contentWarning = ContentWarning.MIXED
    theme = "manhwaindo"

    source {
        lang = "id"
        baseUrl = "https://www.manhwaindo.my"
    }
}
