import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nivera Fansub"
    versionCode = 5
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "tr"
        baseUrl = "https://niverafansub.dev"
    }
}
