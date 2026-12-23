import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Maid - Manga"
    versionCode = 11
    contentWarning = ContentWarning.MIXED
    theme = "zmanga"

    source {
        lang = "id"
        baseUrl = "https://www.maid.my.id"
    }
}
