import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Mangas No Sekai"
    versionCode = 21
    contentWarning = ContentWarning.SAFE
    theme = "madara"

    source {
        lang = "es"
        baseUrl = "https://mangasnosekai.com"
    }
}

dependencies {

    implementation(project(":lib:synchrony"))
}
