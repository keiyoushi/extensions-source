import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Revistas e Quadrinhos"
    versionCode = 1
    contentWarning = ContentWarning.NSFW

    source {
        lang = "pt"
        baseUrl = "https://revistasequadrinhos.com"
    }
}
