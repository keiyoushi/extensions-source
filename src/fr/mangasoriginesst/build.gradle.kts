import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangas Origines (unoriginal)"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "crunchyscanst"

    source {
        lang = "fr"
        baseUrl = "https://mangas-origines.st"
    }
}
