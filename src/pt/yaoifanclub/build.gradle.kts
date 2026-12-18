import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Yaoi Fan Club"
    versionCode = 3
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "pt-BR"
        baseUrl = "https://yaoifanclub.com"
        versionId = 2
    }
}
