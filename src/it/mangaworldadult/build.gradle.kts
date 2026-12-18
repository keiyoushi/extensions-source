import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangaworldAdult"
    versionCode = 0
    contentWarning = ContentWarning.NSFW
    theme = "mangaworld"

    source {
        lang = "it"
        baseUrl = "https://www.mangaworldadult.org"
    }
}
