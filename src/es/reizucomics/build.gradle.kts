import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Reizu Comics"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "es"
        baseUrl = "https://reizucomics.com"
    }
}
