import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Read Vagabond Manga"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://readbagabondo.com"
    }
}
