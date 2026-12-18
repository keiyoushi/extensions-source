import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Line Manga"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        lang = "ja"
        baseUrl = "https://manga.line.me"
    }
}
