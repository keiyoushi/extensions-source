import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Bakaloli"
    versionCode = 2
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

    source {
        lang = "en"
        baseUrl = "https://bakaloli.eu"
    }

    deeplink {
        path("/..*")
    }
}

dependencies {
    implementation(project(":lib:cronet"))
    implementation(project(":lib:webviewpatch"))
}
