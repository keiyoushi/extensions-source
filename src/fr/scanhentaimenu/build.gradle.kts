import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "X-Manga"
    versionCode = 61
    contentWarning = ContentWarning.NSFW

    source {
        lang = "fr"
        baseUrl = "https://x-manga.org"
        versionId = 2
    }
}
