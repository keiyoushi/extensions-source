import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaTime"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ar"
        baseUrl = "https://mangatime.org"
    }
}
