import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangalink"
    versionCode = 5
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        name = "مانجا لينك"
        lang = "ar"
        baseUrl {
            custom("https://link-manga.net")
        }
    }
}
