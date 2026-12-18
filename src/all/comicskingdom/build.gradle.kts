import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ComicsKingdom"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    listOf("en", "es").forEach {
        source {
            name = "Comics Kingdom"
            lang = it
            baseUrl = "https://wp.comicskingdom.com"
        }
    }
}
