import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ChaosTrad"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "fr"
        baseUrl = "https://chaostrad.fr"
    }
}
