import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "DxD Fansub"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "tr"
        baseUrl = "https://dxdfansub.com"
    }

    deeplink {
        path("/manga/..*")
    }
}

dependencies {
    implementation(project(":lib:aessiv"))
    implementation(project(":lib:ece"))
}
