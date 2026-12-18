import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Little Tyrant"
    versionCode = 14
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "pt-BR"
        baseUrl = "https://tiraninha.world"
    }
}
