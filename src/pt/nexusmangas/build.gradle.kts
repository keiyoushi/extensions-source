import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Nexus Mangás"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        lang = "pt-BR"
        baseUrl = "https://www.nexusmangas.com"
    }
}
