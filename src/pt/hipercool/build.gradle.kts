import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HipercooL"
    versionCode = 55
    contentWarning = ContentWarning.NSFW
    theme = "hiper"

    source {
        name = "Hipercool"
        lang = "pt-BR"
        baseUrl {
            custom("https://lerhentais.com")
        }
        id = 2379514871370953957
    }
}
