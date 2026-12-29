import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dilar"
    versionCode = 25
    contentWarning = ContentWarning.SAFE

    source {
        lang = "ar"
        baseUrl = "https://dilar.tube"
        versionId = 2
    }

    deeplink {
        path("/series/..*")
        path("/reader/..*")
    }
}

dependencies {
    implementation(project(":lib:aessiv"))
    implementation(project(":lib:ece"))
}
