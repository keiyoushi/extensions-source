import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "EnchiladaScan"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "es"
        baseUrl = "https://enchiladascan.github.io/enchiladaweb"
    }
}
