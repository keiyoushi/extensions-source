import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Line Manga"
    versionCode = 3
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://manga.line.me"
    }
}
