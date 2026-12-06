import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Saturday Morning Breakfast Comics"
    versionCode = 2
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://smbc-comics.com"
    }
}

dependencies {

    implementation(project(":lib:textinterceptor"))
}
