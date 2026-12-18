import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Comic Nettai"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ja"
        baseUrl = "https://www.comicnettai.com"
    }
}

dependencies {
    implementation(project(":lib:publus"))
}
