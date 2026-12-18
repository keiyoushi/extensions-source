import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangalay"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "id"
        baseUrl = "http://mangalay.blogspot.com"
    }
}
