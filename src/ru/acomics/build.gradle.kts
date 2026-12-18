import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "AComics"
    versionCode = 10
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ru"
        baseUrl = "https://acomics.ru"
    }
}
