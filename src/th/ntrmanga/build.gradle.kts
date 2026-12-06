import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NTR-Manga"
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    theme = "mangathemesia"

    source {
        lang = "th"
        baseUrl = "https://www.ntr-manga.net"
    }
}
