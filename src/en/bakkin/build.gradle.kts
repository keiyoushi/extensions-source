import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Bakkin"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "bakkin"

    source {
        lang = "en"
        baseUrl = "https://bakkin.moe/reader/"
    }
}
