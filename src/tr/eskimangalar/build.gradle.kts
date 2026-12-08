import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Eski Mangalar"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "uzaymanga"

    source {
        lang = "tr"
        baseUrl = "https://eskimangalar.com"
    }
}
