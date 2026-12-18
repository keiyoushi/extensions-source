import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga One"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://manga-one.com"
    }
}
