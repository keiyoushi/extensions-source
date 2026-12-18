import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Gölge Bahçesi"
    versionCode = 4
    contentWarning = ContentWarning.SAFE

    source {
        lang = "tr"
        baseUrl = "https://golgebahcesi.com"
        versionId = 2
    }

    deeplink {
        path("/manga/..*")
    }
}

dependencies {
    implementation(project(":lib:aessiv"))
    implementation(project(":lib:ece"))
}
