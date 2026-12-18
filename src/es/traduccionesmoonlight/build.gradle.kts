import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Traducciones Moonlight"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "moonlighttl"

    source {
        lang = "es"
        baseUrl = "https://traduccionesmoonlight.com"
        versionId = 3
    }
}
