import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Bangla Manga"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://www.banglamanga.com"
        lang = "bn"
    }
}
