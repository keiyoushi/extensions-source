import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Read Comics Online"
    versionCode = 2
    contentWarning = ContentWarning.SAFE
    theme = "mmrcms"

    source {
        lang = "en"
        baseUrl = "https://readcomicsonline.ru"
    }
}
