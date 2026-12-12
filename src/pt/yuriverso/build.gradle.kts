import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Yuri on Air"
    versionCode = 7
    contentWarning = ContentWarning.MIXED
    theme = "madara"

    source {
        lang = "pt-BR"
        baseUrl = "https://yurionair.top"
        id = 4476506734614164770L
    }
}

dependencies {
    implementation(project(":lib:cronet"))
}
