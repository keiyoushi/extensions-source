import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Pink Rosa"
    versionCode = 2
    contentWarning = ContentWarning.SAFE
    theme = "zeistmanga"

    source {
        lang = "pt-BR"
        baseUrl = "https://scanpinkrosa.blogspot.com"
    }
}
