import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Leitura Manga"
    versionCode = 2
    contentWarning = ContentWarning.MIXED

    source {
        name = "Leitura Mangá"
        lang = "pt-BR"
        baseUrl = "https://leituramanga.net"
    }
}
