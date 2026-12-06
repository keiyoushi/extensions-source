import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Broccoli Soup"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://politeandgood.com"
    }
}

dependencies {

    implementation(project(":lib:textinterceptor"))
}
