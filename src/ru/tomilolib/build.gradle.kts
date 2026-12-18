import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Tomilo-lib"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ru"
        baseUrl = "https://tomilo-lib.ru"
    }
}
