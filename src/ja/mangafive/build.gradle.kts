import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga-5"
    versionCode = 3
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://manga-5.com"
    }
}

dependencies {
    implementation(project(":lib:publus"))
}
