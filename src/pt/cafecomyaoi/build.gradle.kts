import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Café com Yaoi"
    versionCode = 3
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "pt-BR"
        baseUrl = "https://cafecomyaoi.com.br"
    }
}
