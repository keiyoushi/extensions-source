import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Tapas"
    versionCode = 6
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://tapas.io"
        versionId = 2
    }

    deeplink {
        path("/series/..*")
    }
}

dependencies {

    implementation(project(":lib:textinterceptor"))
}
