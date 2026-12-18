import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ToonLivre"
    versionCode = 91
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://toonlivre.net"
        lang = "pt-BR"
        id = 2834885536325274328L
    }
}
