import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manta Comics"
    versionCode = 13
    contentWarning = ContentWarning.MIXED

    listOf("en", "es").forEach {
        source {
            name = "Manta"
            lang = it
            baseUrl = "https://manta.net/$it"
        }
    }
}

dependencies {
    implementation(project(":lib:i18n"))
    implementation(project(":lib:textinterceptor"))
}
