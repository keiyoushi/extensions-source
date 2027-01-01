import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "BatCave"
    versionCode = 21
    contentWarning = ContentWarning.MIXED

    source {
        lang = "en"
        baseUrl = "https://batcave.biz"
    }

    deeplink {
        path("/..*-..*\\.html")
        path("/reader/..*/..*")
    }
}

dependencies {
    implementation(project(":lib:ece"))
}
