import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Draft"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        name = "MangaDraft"
        lang = "all"
        baseUrl = "https://www.mangadraft.com"
    }
}
