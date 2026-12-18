import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ComicLand"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://comicland.org"
    }
}
