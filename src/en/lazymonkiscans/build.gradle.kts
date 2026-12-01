import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Lazy Monki Scans"
    versionCode = 3
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

    source {
        lang = "en"
        baseUrl = "https://lazy-monki-scans.netlify.app"
    }

    deeplink {
        path("/")
    }
}

dependencies {
    implementation(project(":lib:firestore"))
}
