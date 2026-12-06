import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Leitor Reverse"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "zeistmanga"

    source {
        lang = "pt-BR"
        baseUrl = "https://leitorreverse.blogspot.com"
    }
}
