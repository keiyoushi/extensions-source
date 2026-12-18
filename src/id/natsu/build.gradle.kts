import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Natsu"
    versionCode = 34
    contentWarning = ContentWarning.SAFE
    theme = "natsuid"

    source {
        lang = "id"
        baseUrl = "https://natsu.one"
    }
}
