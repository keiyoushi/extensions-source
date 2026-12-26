import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangatellers"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "foolslide"

    source {
        lang = "en"
        baseUrl = "https://reader.mangatellers.gr"
    }
}

dependencies {
    implementation(project(":lib:webshield"))
}
