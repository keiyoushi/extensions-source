import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Commit Strip"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    listOf("en", "fr").forEach {
        source {
            lang = it
            baseUrl = "https://www.commitstrip.com"
        }
    }
}
