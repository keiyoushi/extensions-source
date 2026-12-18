import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Gone with the Blastwave"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://www.blastwave-comic.com"
    }
}
