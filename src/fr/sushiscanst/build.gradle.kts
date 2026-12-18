import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Sushiscan (unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "crunchyscanst"

    source {
        lang = "fr"
        baseUrl = "https://sushiscan.st"
    }
}
